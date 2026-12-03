"""Agrega al AndroidManifest.xml lo que necesitan los plugins propios:

- el actualizador interno: permiso para instalar paquetes y el FileProvider
  del APK descargado;
- compartir hacia Inventario: que la app salga en el menú "Compartir" de
  Temu, el navegador y cualquier otra app que comparta un enlace.
"""
import sys
import re

path = sys.argv[1]
s = open(path, encoding='utf-8').read()

# --- actualizador interno ---
perm = '<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />'
if 'REQUEST_INSTALL_PACKAGES' not in s:
    s = s.replace('</manifest>', '    ' + perm + '\n</manifest>', 1)

# --- notificaciones locales (avisos de stock bajo) ---
# huella o rostro para desbloquear: sin USE_BIOMETRIC Android rechaza la consulta y la opción no aparece
for p in ('POST_NOTIFICATIONS', 'RECEIVE_BOOT_COMPLETED', 'USE_BIOMETRIC', 'USE_FINGERPRINT'):
    if p not in s:
        s = s.replace('</manifest>', '    <uses-permission android:name="android.permission.' + p + '" />\n</manifest>', 1)

provider = '''        <provider
            android:name="com.tienda.inventario.UpdateFileProvider"
            android:authorities="${applicationId}.updates"
            android:exported="false"
            android:grantUriPermissions="true">
            <meta-data
                android:name="android.support.FILE_PROVIDER_PATHS"
                android:resource="@xml/update_paths" />
        </provider>
'''
if 'UpdateFileProvider' not in s:
    if '</application>' not in s:
        sys.exit('No encontré </application> en el manifiesto')
    s = s.replace('</application>', provider + '    </application>', 1)

# --- compartir un enlace hacia la app ---
compartir = '''
            <intent-filter>
                <action android:name="android.intent.action.SEND" />
                <category android:name="android.intent.category.DEFAULT" />
                <data android:mimeType="text/plain" />
            </intent-filter>
'''
if 'android.intent.action.SEND' not in s:
    # dentro de la etiqueta <activity> de MainActivity, antes de cerrarla
    m = re.search(r'<activity\b[^>]*android:name="[^"]*MainActivity"[\s\S]*?</activity>', s)
    if not m:
        sys.exit('No encontré la actividad MainActivity en el manifiesto')
    act = m.group(0)
    s = s.replace(act, act.replace('</activity>', compartir + '        </activity>'), 1)

open(path, 'w', encoding='utf-8').write(s)
print('Manifiesto listo: actualizador, compartir enlaces y notificaciones')
