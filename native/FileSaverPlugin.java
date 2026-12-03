package com.tienda.inventario;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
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
 * Guarda un archivo de texto donde el usuario elija, con la pantalla
 * "Guardar como" de Android (Storage Access Framework). No pide permisos.
 *
 * JS: Capacitor.Plugins.FileSaver.save({fileName, mimeType, data})
 *     -> {saved:true, uri} o {saved:false} si el usuario canceló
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
            // Se escribe por trozos de texto (UTF-8), sin crear una copia gigante en bytes
            java.io.Writer w = new java.io.OutputStreamWriter(new FileOutputStream(pendiente()), StandardCharsets.UTF_8);
            try {
                int len = data.length();
                for (int i = 0; i < len; i += 32768) w.write(data, i, Math.min(32768, len - i));
            } finally {
                w.close();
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
}
