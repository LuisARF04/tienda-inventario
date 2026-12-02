package com.tienda.inventario;

import android.content.Intent;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Recibe lo que otras apps (Temu, Shein, el navegador...) comparten hacia
 * Inventario. La web lo recoge con ShareTarget.consumir() y también escucha
 * el evento 'shareReceived' por si la app ya estaba abierta.
 */
@CapacitorPlugin(name = "ShareTarget")
public class ShareTargetPlugin extends Plugin {

    private static String pendiente = null;
    private static ShareTargetPlugin activo = null;

    /** Guarda el texto compartido y avisa a la web si ya está lista. */
    public static void guardar(Intent intent) {
        if (intent == null) return;
        String accion = intent.getAction();
        if (!Intent.ACTION_SEND.equals(accion) && !Intent.ACTION_VIEW.equals(accion)) return;

        String texto = null;
        if (Intent.ACTION_SEND.equals(accion)) {
            texto = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (texto == null) {
                CharSequence cs = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
                if (cs != null) texto = cs.toString();
            }
        } else if (intent.getData() != null) {
            String u = intent.getData().toString();
            // Solo enlaces web: el esquema propio de Capacitor no cuenta
            if (u.startsWith("http://") || u.startsWith("https://")) texto = u;
        }
        if (texto == null || texto.trim().isEmpty()) return;

        pendiente = texto;
        // Que no se vuelva a procesar si Android reentrega el mismo intent
        intent.removeExtra(Intent.EXTRA_TEXT);
        intent.setAction(null);

        if (activo != null) {
            JSObject ev = new JSObject();
            ev.put("texto", texto);
            activo.notifyListeners("shareReceived", ev);
        }
    }

    @Override
    public void load() {
        activo = this;
    }

    /** Devuelve el texto compartido una sola vez. */
    @PluginMethod
    public void consumir(PluginCall call) {
        JSObject r = new JSObject();
        r.put("texto", pendiente == null ? "" : pendiente);
        pendiente = null;
        call.resolve(r);
    }
}
