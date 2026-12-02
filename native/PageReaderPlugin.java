package com.tienda.inventario;

import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Abre un enlace en un navegador invisible dentro de la app y saca de ahí el
 * nombre, el precio y la foto del producto. Se usa cuando el servidor no pudo
 * leer la página: aquí la tienda ve un teléfono normal navegando.
 */
@CapacitorPlugin(name = "PageReader")
public class PageReaderPlugin extends Plugin {

    // Lee la página ya pintada: primero las etiquetas de vista previa, luego
    // los datos estructurados y, de último, el precio visible.
    private static final String EXTRACTOR =
        "(function(){try{" +
        "var g=function(sel){var e=document.querySelector(sel);return e?(e.content||e.getAttribute('content')||'').trim():''};" +
        "var o={};" +
        "o.name=g('meta[property=\"og:title\"]')||g('meta[name=\"twitter:title\"]')||'';" +
        "o.image=g('meta[property=\"og:image\"]')||g('meta[name=\"twitter:image\"]')||'';" +
        "o.price=g('meta[property=\"product:price:amount\"]')||g('meta[property=\"og:price:amount\"]')||'';" +
        "o.currency=g('meta[property=\"product:price:currency\"]')||'';" +
        "try{var ss=document.querySelectorAll('script[type=\"application/ld+json\"]');" +
        "for(var i=0;i<ss.length;i++){var d=JSON.parse(ss[i].textContent);" +
        "var arr=Array.isArray(d)?d:(d['@graph']||[d]);" +
        "for(var j=0;j<arr.length;j++){var p=arr[j];" +
        "if(p&&String(p['@type']||'').toLowerCase().indexOf('product')>=0){" +
        "if(!o.name&&p.name)o.name=String(p.name);" +
        "if(!o.image&&p.image)o.image=String(Array.isArray(p.image)?p.image[0]:(p.image.url||p.image));" +
        "var of=Array.isArray(p.offers)?p.offers[0]:p.offers;" +
        "if(of){if(!o.price&&of.price!=null)o.price=String(of.price);" +
        "if(!o.currency&&of.priceCurrency)o.currency=String(of.priceCurrency)}}}}}catch(e){}" +
        "if(!o.name){var h=document.querySelector('h1');if(h)o.name=h.innerText.trim().slice(0,200)}" +
        "if(!o.price){var m=(document.body.innerText||'').match(/(?:US\\s*\\$|\\$|USD\\s*)\\s*([0-9]+(?:[.,][0-9]{1,2})?)/);" +
        "if(m){o.price=m[1];o.currency=o.currency||'USD'}}" +
        "if(!o.image){var im=document.querySelector('img[src^=\"http\"]');if(im)o.image=im.src}" +
        "o.titulo=document.title||'';o.url=location.href;" +
        "return JSON.stringify(o)}catch(e){return JSON.stringify({error:String(e)})}})()";

    @PluginMethod
    @SuppressLint("SetJavaScriptEnabled")
    public void leer(final PluginCall call) {
        final String url = call.getString("url", "");
        if (url == null || !url.startsWith("http")) {
            call.reject("Enlace inválido");
            return;
        }
        final int espera = call.getInt("espera", 3500);   // tiempo para que la página se pinte
        final int limite = call.getInt("limite", 25000);  // tope total

        final Handler h = new Handler(Looper.getMainLooper());
        h.post(new Runnable() {
            @Override
            public void run() {
                final WebView wv = new WebView(getContext());
                final boolean[] listo = {false};

                final Runnable[] terminar = new Runnable[1];
                final Runnable[] extraer = new Runnable[1];

                terminar[0] = new Runnable() {
                    @Override
                    public void run() {
                        if (listo[0]) return;
                        listo[0] = true;
                        h.removeCallbacksAndMessages(null);
                        try { wv.stopLoading(); wv.destroy(); } catch (Exception e) { /* ya no existe */ }
                        call.reject("No se pudo leer la página");
                    }
                };

                extraer[0] = new Runnable() {
                    @Override
                    public void run() {
                        if (listo[0]) return;
                        wv.evaluateJavascript(EXTRACTOR, valor -> {
                            if (listo[0]) return;
                            String json = valor;
                            // evaluateJavascript devuelve el texto como literal JSON
                            try {
                                if (json != null && json.length() > 1 && json.charAt(0) == '"') {
                                    json = new org.json.JSONTokener(json).nextValue().toString();
                                }
                                JSObject datos = new JSObject(json);
                                String n = datos.getString("name", "");
                                String p = datos.getString("price", "");
                                if ((n == null || n.isEmpty()) && (p == null || p.isEmpty())) {
                                    return; // todavía no hay nada: esperamos al siguiente intento
                                }
                                listo[0] = true;
                                h.removeCallbacksAndMessages(null);
                                try { wv.stopLoading(); wv.destroy(); } catch (Exception e) { /* ya no existe */ }
                                call.resolve(datos);
                            } catch (Exception e) {
                                /* reintentamos en la siguiente pasada */
                            }
                        });
                    }
                };

                WebSettings s = wv.getSettings();
                s.setJavaScriptEnabled(true);
                s.setDomStorageEnabled(true);
                s.setLoadsImagesAutomatically(false); // no hacen falta las imágenes
                s.setUserAgentString(
                    "Mozilla/5.0 (Linux; Android 13; SM-G991B) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36");

                wv.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                        String u = r.getUrl().toString();
                        // Nada de abrir la app de la tienda: seguimos en la web
                        return !(u.startsWith("http://") || u.startsWith("https://"));
                    }

                    @Override
                    public void onPageFinished(WebView v, String u) {
                        h.postDelayed(extraer[0], espera);
                        h.postDelayed(extraer[0], espera + 3000);
                        h.postDelayed(extraer[0], espera + 7000);
                    }
                });

                h.postDelayed(terminar[0], limite);
                wv.loadUrl(url);
            }
        });
    }
}
