package br.com.vaptvupt.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.Base64;
import androidx.activity.result.ActivityResult;
import androidx.core.content.FileProvider;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import java.io.ByteArrayOutputStream;
import java.io.File;

/**
 * Camera nativa do Vapt-vupt (1.8.85).
 *
 * O plugin generico decodificava a foto em tamanho cheio (50MP)
 * antes de reduzir e derrubava o app no Galaxy ao voltar da
 * camera. Aqui a foto nasce em arquivo no cache, e decodificada
 * JA reduzida (inSampleSize) e so o JPEG pequeno volta para a
 * tela. O caminho pendente fica gravado: se o Android matar o
 * app com a camera aberta, ao reabrir a foto e recuperada por
 * getPendingPhoto e cai de volta no perfil.
 */
@CapacitorPlugin(
    name = "VaptCamera",
    permissions = {
        @Permission(strings = { Manifest.permission.CAMERA }, alias = "camera")
    }
)
public class VaptCameraPlugin extends Plugin {

    private static final String PREFS = "vapt_camera";
    private static final String KEY_PATH = "pending_path";
    private static final String KEY_INPUT = "pending_input";
    private static final String KEY_MAX = "pending_max";
    private static final String KEY_QUALITY = "pending_quality";

    private SharedPreferences prefs() {
        return getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void clearPending() {
        prefs().edit()
            .remove(KEY_PATH).remove(KEY_INPUT)
            .remove(KEY_MAX).remove(KEY_QUALITY)
            .apply();
    }

    @PluginMethod
    public void takePhoto(PluginCall call) {
        if (getPermissionState("camera") != PermissionState.GRANTED) {
            requestPermissionForAlias("camera", call, "cameraPermsCallback");
            return;
        }
        launchCamera(call);
    }

    @PermissionCallback
    private void cameraPermsCallback(PluginCall call) {
        if (getPermissionState("camera") == PermissionState.GRANTED) {
            launchCamera(call);
        } else {
            call.reject("permissao-negada");
        }
    }

    private void launchCamera(PluginCall call) {
        try {
            Activity activity = getActivity();
            if (activity == null) {
                call.reject("sem-tela");
                return;
            }
            if (!activity.getPackageManager()
                    .hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
                call.reject("sem-camera");
                return;
            }
            int maxDim = 512;
            try {
                Integer m = call.getInt("maxDim");
                if (m != null && m >= 128 && m <= 1600) maxDim = m;
            } catch (Exception ignored) {}
            int quality = 72;
            try {
                Integer q = call.getInt("quality");
                if (q != null && q >= 40 && q <= 92) quality = q;
            } catch (Exception ignored) {}
            boolean front = false;
            try {
                Boolean f = call.getBoolean("front");
                if (f != null) front = f;
            } catch (Exception ignored) {}
            String inputId = call.getString("inputId", "");

            File dir = new File(activity.getCacheDir(), "vapt-camera");
            if (!dir.exists()) dir.mkdirs();
            File photoFile = new File(dir,
                "foto-" + System.currentTimeMillis() + ".jpg");

            // grava o pendente ANTES de abrir: sobrevive a morte do processo
            prefs().edit()
                .putString(KEY_PATH, photoFile.getAbsolutePath())
                .putString(KEY_INPUT, inputId == null ? "" : inputId)
                .putInt(KEY_MAX, maxDim)
                .putInt(KEY_QUALITY, quality)
                .commit();

            Uri uri = FileProvider.getUriForFile(activity,
                activity.getPackageName() + ".fileprovider", photoFile);
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if (front) {
                // camera frontal para foto de perfil (Samsung honra)
                intent.putExtra("android.intent.extras.CAMERA_FACING", 1);
                intent.putExtra("android.intent.extras.LENS_FACING_FRONT", 1);
                intent.putExtra("android.intent.extra.USE_FRONT_CAMERA", true);
            }
            startActivityForResult(call, intent, "cameraResult");
        } catch (Exception e) {
            clearPending();
            call.reject("camera-nao-abriu");
        }
    }

    @ActivityCallback
    private void cameraResult(PluginCall call, ActivityResult result) {
        String path = prefs().getString(KEY_PATH, null);
        if (result.getResultCode() != Activity.RESULT_OK
                || path == null) {
            deleteQuietly(path);
            clearPending();
            JSObject ret = new JSObject();
            ret.put("cancelled", true);
            call.resolve(ret);
            return;
        }
        int maxDim = prefs().getInt(KEY_MAX, 512);
        int quality = prefs().getInt(KEY_QUALITY, 72);
        String inputId = prefs().getString(KEY_INPUT, "");
        processAsync(path, maxDim, quality, inputId, call);
    }

    /**
     * Foto que voltou com o app morto: a tela chama ao abrir.
     * So devolve se o arquivo tem foto de verdade; arquivo vazio
     * (camera fechada sem fotografar) e limpo em silencio.
     */
    @PluginMethod
    public void getPendingPhoto(PluginCall call) {
        String path = prefs().getString(KEY_PATH, null);
        if (path == null) {
            JSObject ret = new JSObject();
            ret.put("cancelled", true);
            call.resolve(ret);
            return;
        }
        File f = new File(path);
        if (!f.exists() || f.length() < 1024) {
            deleteQuietly(path);
            clearPending();
            JSObject ret = new JSObject();
            ret.put("cancelled", true);
            call.resolve(ret);
            return;
        }
        int maxDim = prefs().getInt(KEY_MAX, 512);
        int quality = prefs().getInt(KEY_QUALITY, 72);
        String inputId = prefs().getString(KEY_INPUT, "");
        processAsync(path, maxDim, quality, inputId, call);
    }

    private void processAsync(final String path, final int maxDim,
            final int quality, final String inputId,
            final PluginCall call) {
        new Thread(() -> {
            try {
                JSObject ret = processPhoto(path, maxDim, quality);
                ret.put("inputId", inputId == null ? "" : inputId);
                deleteQuietly(path);
                clearPending();
                call.resolve(ret);
            } catch (Exception e) {
                deleteQuietly(path);
                clearPending();
                call.reject("foto-nao-processou");
            }
        }).start();
    }

    /** Decodifica JA reduzido: nunca a foto gigante na memoria. */
    private JSObject processPhoto(String path, int maxDim, int quality)
            throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new Exception("sem-imagem");
        }
        int sample = 1;
        int w = bounds.outWidth;
        int h = bounds.outHeight;
        while (Math.max(w / (sample * 2), h / (sample * 2)) >= maxDim) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap bitmap = BitmapFactory.decodeFile(path, opts);
        if (bitmap == null) throw new Exception("sem-imagem");

        // orientacao da foto (EXIF), sem decodificar de novo
        try {
            ExifInterface exif = new ExifInterface(path);
            int orientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL);
            Matrix matrix = new Matrix();
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    matrix.postRotate(90); break;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    matrix.postRotate(180); break;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    matrix.postRotate(270); break;
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                    matrix.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                    matrix.postScale(1, -1); break;
                default:
                    matrix = null;
            }
            if (matrix != null) {
                Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0,
                    bitmap.getWidth(), bitmap.getHeight(), matrix, true);
                if (rotated != bitmap) {
                    bitmap.recycle();
                    bitmap = rotated;
                }
            }
        } catch (Exception ignored) {}

        int bw = bitmap.getWidth();
        int bh = bitmap.getHeight();
        int longest = Math.max(bw, bh);
        if (longest > maxDim) {
            float scale = (float) maxDim / (float) longest;
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap,
                Math.max(1, Math.round(bw * scale)),
                Math.max(1, Math.round(bh * scale)), true);
            if (scaled != bitmap) {
                bitmap.recycle();
                bitmap = scaled;
            }
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out);
        JSObject ret = new JSObject();
        ret.put("base64String",
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP));
        ret.put("width", bitmap.getWidth());
        ret.put("height", bitmap.getHeight());
        ret.put("bytes", out.size());
        bitmap.recycle();
        return ret;
    }

    private void deleteQuietly(String path) {
        try {
            if (path != null) new File(path).delete();
        } catch (Exception ignored) {}
    }
}
