package com.tienda.inventario;

import android.content.Intent;
import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        // Plugins propios de la app (código en esta misma carpeta)
        registerPlugin(ApkUpdaterPlugin.class);
        registerPlugin(FileSaverPlugin.class);
        registerPlugin(ShareTargetPlugin.class);
        registerPlugin(PageReaderPlugin.class);
        registerPlugin(BiometricPlugin.class);
        super.onCreate(savedInstanceState);
        ShareTargetPlugin.guardar(getIntent());
    }

    // Cuando la app ya estaba abierta y comparten algo hacia ella
    @Override
    public void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        ShareTargetPlugin.guardar(intent);
    }
}
