package com.tienda.inventario;

import android.app.Activity;
import android.content.Context;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.util.concurrent.Executor;

/**
 * Huella o rostro del teléfono para desbloquear la app (Android 10 o más nuevo).
 *
 * JS: Capacitor.Plugins.Biometric.disponible() -> {ok:boolean}
 *     Capacitor.Plugins.Biometric.verificar({titulo, cancelar}) -> {ok:true} o error
 */
@CapacitorPlugin(name = "Biometric")
public class BiometricPlugin extends Plugin {

    @PluginMethod
    public void disponible(PluginCall call) {
        boolean ok = false;
        int cod = -1;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                BiometricManager bm = (BiometricManager) getContext().getSystemService(Context.BIOMETRIC_SERVICE);
                if (bm != null) {
                    int r = Build.VERSION.SDK_INT >= 30
                        ? bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                        : bm.canAuthenticate();
                    cod = r;
                    ok = r == BiometricManager.BIOMETRIC_SUCCESS;
                }
            }
        } catch (Exception e) {
            ok = false;
        }
        JSObject r = new JSObject();
        r.put("ok", ok);
        r.put("codigo", cod);
        call.resolve(r);
    }

    @PluginMethod
    public void verificar(final PluginCall call) {
        if (Build.VERSION.SDK_INT < 29) {
            call.reject("No disponible en este Android");
            return;
        }
        final Activity act = getActivity();
        final boolean[] listo = {false};
        act.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    Executor ex = act.getMainExecutor();
                    BiometricPrompt.Builder b = new BiometricPrompt.Builder(act)
                        .setTitle(call.getString("titulo", "Desbloquear Inventario"))
                        .setNegativeButton(call.getString("cancelar", "Usar PIN"), ex,
                            (d, w) -> {
                                if (listo[0]) return;
                                listo[0] = true;
                                call.reject("cancelado");
                            });
                    if (Build.VERSION.SDK_INT >= 30) {
                        b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK);
                    }
                    BiometricPrompt bp = b.build();
                    bp.authenticate(new CancellationSignal(), ex, new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            if (listo[0]) return;
                            listo[0] = true;
                            JSObject r = new JSObject();
                            r.put("ok", true);
                            call.resolve(r);
                        }

                        @Override
                        public void onAuthenticationError(int code, CharSequence msg) {
                            if (listo[0]) return;
                            listo[0] = true;
                            call.reject(msg != null ? msg.toString() : "error");
                        }
                    });
                } catch (Exception e) {
                    if (listo[0]) return;
                    listo[0] = true;
                    call.reject("No se pudo abrir la huella");
                }
            }
        });
    }
}
