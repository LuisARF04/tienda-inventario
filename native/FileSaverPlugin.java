package com.tienda.inventario;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import androidx.core.content.FileProvider;
import androidx.activity.result.ActivityResult;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Guarda y comparte archivos.
 *
 * save({fileName, mimeType, data, base64?})      "Guardar como" de Android (SAF), sin permisos.
 *     -> {saved:true, uri} o {saved:false} si el usuario canceló
 * saveAuto({fileName, mimeType, data, base64?})  guarda sin preguntar en Documentos/Inventario
 *     -> {saved:true, ruta}
 * share({fileName, mimeType, data, base64?})     abre el menú Compartir de Android con el archivo
 *
 * Con base64:true, "data" es un archivo binario (Excel, PDF) codificado en base64.
 */
@CapacitorPlugin(name = "FileSaver")
public class FileSaverPlugin extends Plugin {

    // Archivo temporal donde queda el contenido mientras el usuario elige dónde guardarlo.
    // Si Android cierra la app (poca memoria) mientras está la pantalla "Guardar como",
    // la llamada de JS se pierde, pero el contenido sigue aquí y se guarda igual al volver.
    private File pendiente() {
        return new File(getContext().getFilesDir(), "guardar_pendiente.bin");
    }

    /** Copia por trozos: nunca tiene el archivo completo en memoria. */
    private static void copiar(java.io.InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        out.flush();
    }

    @PluginMethod
    public void save(PluginCall call) {
        String data = call.getString("data");
        if (data == null) {
            call.reject("No hay datos para guardar");
            return;
        }
        try {
            if (Boolean.TRUE.equals(call.getBoolean("base64", false))) {
                // Archivo binario (Excel, PDF): pesa poco
                FileOutputStream fo = new FileOutputStream(pendiente());
                try {
                    fo.write(Base64.decode(data, Base64.DEFAULT));
                } finally {
                    fo.close();
                }
            } else {
                // Texto (respaldo): por trozos, sin crear una copia gigante en bytes
                java.io.Writer w = new java.io.OutputStreamWriter(new FileOutputStream(pendiente()), StandardCharsets.UTF_8);
                try {
                    int len = data.length();
                    for (int i = 0; i < len; i += 32768) w.write(data, i, Math.min(32768, len - i));
                } finally {
                    w.close();
                }
            }
        } catch (Throwable e) {
            pendiente().delete();
            call.reject("No se pudo preparar el archivo: " + e);
            return;
        }
        data = null;
        call.getData().remove("data");
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(call.getString("mimeType", "application/json"));
        i.putExtra(Intent.EXTRA_TITLE, call.getString("fileName", "respaldo.json"));
        startActivityForResult(call, i, "onSaveResult");
    }

    @ActivityCallback
    private void onSaveResult(PluginCall call, ActivityResult result) {
        File pend = pendiente();
        Intent data = result.getData();
        if (result.getResultCode() != Activity.RESULT_OK || data == null || data.getData() == null) {
            pend.delete();
            if (call != null) {
                JSObject r = new JSObject();
                r.put("saved", false);
                call.resolve(r);
            }
            return;
        }
        Uri uri = data.getData();
        try {
            if (!pend.exists()) throw new Exception("no quedó el contenido a guardar");
            OutputStream os;
            try {
                os = getContext().getContentResolver().openOutputStream(uri, "wt");
            } catch (Exception e) {
                os = getContext().getContentResolver().openOutputStream(uri, "w");
            }
            if (os == null) throw new Exception("no se pudo abrir el archivo");
            java.io.FileInputStream in = new java.io.FileInputStream(pend);
            try {
                copiar(in, os);
            } finally {
                in.close();
                os.close();
            }
        } catch (Throwable e) {
            String m = e.getMessage();
            pend.delete();
            if (call != null) call.reject("No se pudo guardar el archivo" + (m != null ? ": " + m : ""));
            return;
        }
        pend.delete();
        if (call != null) {
            JSObject r = new JSObject();
            r.put("saved", true);
            r.put("uri", uri.toString());
            call.resolve(r);
        } else {
            // La app se reinició mientras se elegía el lugar: se avisa al abrir
            getContext().getSharedPreferences("filesaver", 0).edit().putBoolean("recuperado", true).apply();
        }
    }

    /** Si la app se reinició durante "Guardar como" pero el archivo sí se guardó: {recuperado:true} (una sola vez). */
    @PluginMethod
    public void recuperado(PluginCall call) {
        android.content.SharedPreferences sp = getContext().getSharedPreferences("filesaver", 0);
        boolean r = sp.getBoolean("recuperado", false);
        if (r) sp.edit().putBoolean("recuperado", false).apply();
        JSObject o = new JSObject();
        o.put("recuperado", r);
        call.resolve(o);
    }

    private static byte[] bytesDe(PluginCall call) {
        String d = call.getString("data", "");
        if (Boolean.TRUE.equals(call.getBoolean("base64", false))) {
            return Base64.decode(d, Base64.DEFAULT);
        }
        return d.getBytes(StandardCharsets.UTF_8);
    }

    /** Guarda sin preguntar en Documentos/Inventario (copias automáticas). */
    @PluginMethod
    public void saveAuto(PluginCall call) {
        if (call.getString("data") == null) {
            call.reject("No hay datos para guardar");
            return;
        }
        String fileName = call.getString("fileName", "respaldo.json");
        String mime = call.getString("mimeType", "application/json");
        byte[] bytes = bytesDe(call);
        try {
            String ruta;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentResolver cr = getContext().getContentResolver();
                Uri col = MediaStore.Files.getContentUri("external");
                String rel = Environment.DIRECTORY_DOCUMENTS + "/Inventario";
                Uri existente = null;
                Cursor c = cr.query(col, new String[]{MediaStore.MediaColumns._ID},
                    MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                    new String[]{fileName, rel + "%"}, null);
                if (c != null) {
                    try {
                        if (c.moveToFirst()) existente = ContentUris.withAppendedId(col, c.getLong(0));
                    } finally {
                        c.close();
                    }
                }
                if (existente == null) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                    v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, rel);
                    existente = cr.insert(col, v);
                }
                if (existente == null) throw new Exception("no se pudo crear el archivo");
                OutputStream os = cr.openOutputStream(existente, "wt");
                if (os == null) throw new Exception("no se pudo abrir el archivo");
                try {
                    os.write(bytes);
                    os.flush();
                } finally {
                    os.close();
                }
                ruta = rel + "/" + fileName;
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "Inventario");
                if (!dir.exists() && !dir.mkdirs()) throw new Exception("no se pudo crear la carpeta");
                FileOutputStream os = new FileOutputStream(new File(dir, fileName));
                try {
                    os.write(bytes);
                    os.flush();
                } finally {
                    os.close();
                }
                ruta = "Documents/Inventario/" + fileName;
            }
            JSObject r = new JSObject();
            r.put("saved", true);
            r.put("ruta", ruta);
            call.resolve(r);
        } catch (Exception e) {
            String m = e.getMessage();
            call.reject("No se pudo guardar la copia" + (m != null ? ": " + m : ""));
        }
    }

    /** Abre el menú Compartir de Android con el archivo (WhatsApp, Drive, correo...). */
    @PluginMethod
    public void share(PluginCall call) {
        if (call.getString("data") == null) {
            call.reject("No hay datos para compartir");
            return;
        }
        String fileName = call.getString("fileName", "archivo");
        String mime = call.getString("mimeType", "application/octet-stream");
        try {
            File dir = new File(getContext().getCacheDir(), "updates");
            if (!dir.exists() && !dir.mkdirs()) throw new Exception("no se pudo preparar el archivo");
            File f = new File(dir, fileName);
            FileOutputStream os = new FileOutputStream(f);
            try {
                os.write(bytesDe(call));
                os.flush();
            } finally {
                os.close();
            }
            Uri uri = FileProvider.getUriForFile(getContext(), getContext().getPackageName() + ".updates", f);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType(mime);
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.putExtra(Intent.EXTRA_SUBJECT, fileName);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(i, call.getString("titulo", "Compartir"));
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(chooser);
            call.resolve();
        } catch (Exception e) {
            String m = e.getMessage();
            call.reject("No se pudo compartir" + (m != null ? ": " + m : ""));
        }
    }
}
