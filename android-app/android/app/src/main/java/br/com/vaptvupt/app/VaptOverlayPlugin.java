package br.com.vaptvupt.app;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Sobreposicao da chamada (1.8.90, pedido do dono apos ver as
 * permissoes do 99): com a permissao "exibir sobre outros apps",
 * a chamada de corrida/socorro aparece em tela cheia POR CIMA de
 * qualquer outro app, com Aceitar/Recusar ao toque. Tocar traz o
 * Vapt-vupt para a frente e entrega a acao para a tela (JS), que
 * aceita/recusa pelo mesmo caminho de sempre.
 *
 * Sem a permissao nada quebra: show() responde shown=false e a
 * chamada continua dentro do app + notificacao, como antes.
 * A permissao so e concedida pelo entregador nas configuracoes
 * do Android (openSettings leva direto para a tela certa).
 */
@CapacitorPlugin(name = "VaptOverlay")
public class VaptOverlayPlugin extends Plugin {

    private static View overlayView = null;
    private static String pendingAction = null;
    private static String pendingKind = null;
    private static String pendingId = null;
    private static long pendingAt = 0;
    private static Ringtone ringtone = null;
    private static PowerManager.WakeLock wakeLock = null;
    private static String currentId = null;
    private static Bitmap mapBitmap = null;
    private static ImageView mapImageView = null;
    private static TextView countdownView = null;
    private static TextView countdownMapView = null;
    private static long expiresAt = 0;
    private static final Handler tickHandler =
            new Handler(Looper.getMainLooper());
    private static final Runnable tickRunnable = new Runnable() {
        @Override public void run() {
            long remain = Math.max(0,
                    (expiresAt - System.currentTimeMillis() + 999) / 1000);
            String txt = remain + "s para aceitar";
            if (countdownView != null) countdownView.setText(txt);
            if (countdownMapView != null) countdownMapView.setText(txt);
            if (overlayView != null && remain > 0) {
                tickHandler.postDelayed(this, 500);
            }
        }
    };

    private boolean canDraw() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        return Settings.canDrawOverlays(getContext());
    }

    @PluginMethod
    public void check(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("granted", canDraw());
        call.resolve(ret);
    }

    @PluginMethod
    public void openSettings(PluginCall call) {
        try {
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getContext().getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            JSObject ret = new JSObject();
            ret.put("opened", true);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("sem-configuracao");
        }
    }

    @PluginMethod
    public void show(final PluginCall call) {
        if (!canDraw()) {
            JSObject ret = new JSObject();
            ret.put("shown", false);
            ret.put("reason", "sem-permissao");
            call.resolve(ret);
            return;
        }
        final String title = call.getString("title", "Nova entrega!");
        final String body = call.getString("body", "");
        final String value = call.getString("value", "");
        final String kind = call.getString("kind", "corrida");
        final String id = call.getString("id", "");
        final String acceptLabel = call.getString("acceptLabel", "ACEITAR");
        final long exp = call.getLong("expiresAt", 0L) == null
                ? 0L : call.getLong("expiresAt", 0L);
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                showWindow(title, body, value, kind, id, acceptLabel, exp);
                startRinging();
                JSObject ret = new JSObject();
                ret.put("shown", true);
                call.resolve(ret);
            } catch (Exception e) {
                JSObject ret = new JSObject();
                ret.put("shown", false);
                ret.put("reason", "erro");
                call.resolve(ret);
            }
        });
    }

    @PluginMethod
    public void hide(PluginCall call) {
        new Handler(Looper.getMainLooper()).post(() -> {
            hideWindow();
            stopRinging();
        });
        call.resolve();
    }

    /** Acao tocada na sobreposicao enquanto a tela ainda nao ouvia. */
    @PluginMethod
    public void getPendingAction(PluginCall call) {
        JSObject ret = new JSObject();
        if (pendingAction != null
                && System.currentTimeMillis() - pendingAt < 120000) {
            ret.put("action", pendingAction);
            ret.put("kind", pendingKind);
            ret.put("id", pendingId);
        }
        pendingAction = null;
        pendingKind = null;
        pendingId = null;
        call.resolve(ret);
    }

    /** Mini mapa da rota gerado pela tela (loja -> bairro aprox.). */
    @PluginMethod
    public void updateMap(final PluginCall call) {
        final String id = call.getString("id", "");
        final String b64 = call.getString("imageBase64", "");
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                if (id != null && id.equals(currentId)
                        && b64 != null && !b64.isEmpty()) {
                    byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                    Bitmap bmp = BitmapFactory.decodeByteArray(
                            bytes, 0, bytes.length);
                    if (bmp != null) {
                        mapBitmap = bmp;
                        if (mapImageView != null) {
                            mapImageView.setImageBitmap(bmp);
                            mapImageView.post(
                                    () -> fitMapImage(mapImageView));
                        }
                    }
                }
            } catch (Exception ignored) {}
        });
        call.resolve();
    }

    /**
     * Toque insistente nativo (bolso/tela desligada/outro app):
     * som de alarme em laco + vibracao repetindo enquanto a
     * chamada estiver na vez (60s). Nao depende do navegador,
     * que o Android pode pausar em segundo plano.
     */
    @PluginMethod
    public void startRing(PluginCall call) {
        new Handler(Looper.getMainLooper()).post(() -> startRinging());
        call.resolve();
    }

    @PluginMethod
    public void stopRing(PluginCall call) {
        new Handler(Looper.getMainLooper()).post(() -> stopRinging());
        call.resolve();
    }

    private void startRinging() {
        try {
            acquireWake();
            if (ringtone == null) {
                Uri uri = RingtoneManager.getDefaultUri(
                        RingtoneManager.TYPE_ALARM);
                if (uri == null) uri = RingtoneManager.getDefaultUri(
                        RingtoneManager.TYPE_NOTIFICATION);
                if (uri != null) {
                    ringtone = RingtoneManager.getRingtone(getContext(), uri);
                    if (ringtone != null) {
                        ringtone.setAudioAttributes(
                                new AudioAttributes.Builder()
                                        .setUsage(AudioAttributes.USAGE_ALARM)
                                        .setContentType(
                                                AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                        .build());
                        if (Build.VERSION.SDK_INT
                                >= Build.VERSION_CODES.P) {
                            ringtone.setLooping(true);
                        }
                    }
                }
            }
            if (ringtone != null && !ringtone.isPlaying()) ringtone.play();
        } catch (Exception ignored) {}
        try {
            Vibrator vib = (Vibrator) getContext().getSystemService(
                    Context.VIBRATOR_SERVICE);
            if (vib != null && vib.hasVibrator()) {
                long[] pattern = {0, 500, 250, 500, 250, 800, 600};
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vib.vibrate(VibrationEffect.createWaveform(pattern, 0));
                } else {
                    vib.vibrate(pattern, 0);
                }
            }
        } catch (Exception ignored) {}
    }

    private void stopRinging() {
        try {
            if (ringtone != null && ringtone.isPlaying()) ringtone.stop();
        } catch (Exception ignored) {}
        try {
            Vibrator vib = (Vibrator) getContext().getSystemService(
                    Context.VIBRATOR_SERVICE);
            if (vib != null) vib.cancel();
        } catch (Exception ignored) {}
        releaseWake();
    }

    /** Acorda a tela para a chamada aparecer mesmo no bolso. */
    private void acquireWake() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) return;
            PowerManager pm = (PowerManager) getContext()
                    .getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            wakeLock = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                            | PowerManager.ACQUIRE_CAUSES_WAKEUP
                            | PowerManager.ON_AFTER_RELEASE,
                    "vaptvupt:chamada");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(70000); // cobre os 60s da vez
        } catch (Exception ignored) {}
    }

    private void releaseWake() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {}
        wakeLock = null;
    }

    private int dp(float v) {
        return Math.round(v * getContext().getResources()
                .getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private void showWindow(String title, String body, String value,
                            final String kind, final String id,
                            String acceptLabel, long exp) {
        hideWindow();
        if (!id.equals(currentId)) mapBitmap = null;
        currentId = id;
        expiresAt = exp > 0 ? exp
                : System.currentTimeMillis() + 60000;
        Context ctx = getContext();
        WindowManager wm = (WindowManager) ctx.getSystemService(
                Context.WINDOW_SERVICE);
        if (wm == null) throw new IllegalStateException("sem-janela");

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#FC0D1A"));
        root.setPadding(dp(20), dp(36), dp(20), dp(24));

        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(30);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        root.addView(t);

        TextView sub = new TextView(ctx);
        sub.setText("Vapt-vupt • chamada tocando agora");
        sub.setTextColor(Color.parseColor("#FFDFD6"));
        sub.setTextSize(15);
        sub.setTypeface(Typeface.DEFAULT_BOLD);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(4), 0, dp(14));
        root.addView(sub);

        countdownView = new TextView(ctx);
        countdownView.setTextColor(Color.WHITE);
        countdownView.setTextSize(24);
        countdownView.setTypeface(Typeface.DEFAULT_BOLD);
        countdownView.setGravity(Gravity.CENTER);
        countdownView.setPadding(0, 0, 0, dp(10));
        root.addView(countdownView);

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(Color.WHITE, 20));
        card.setPadding(dp(18), dp(16), dp(18), dp(16));

        if (value != null && !value.isEmpty()) {
            TextView v = new TextView(ctx);
            v.setText(value);
            v.setTextColor(Color.parseColor("#1E9E62"));
            v.setTextSize(34);
            v.setTypeface(Typeface.DEFAULT_BOLD);
            v.setGravity(Gravity.CENTER);
            card.addView(v);
        }
        TextView b = new TextView(ctx);
        b.setText(body);
        b.setTextColor(Color.parseColor("#1C1712"));
        b.setTextSize(18);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, dp(6), 0, 0);
        card.addView(b);
        root.addView(card);

        // painel do mapa: Ver no mapa mostra, Voltar retorna;
        // temporizador e Aceitar/Recusar continuam visiveis
        final LinearLayout mapPanel = new LinearLayout(ctx);
        mapPanel.setOrientation(LinearLayout.VERTICAL);
        mapPanel.setVisibility(View.GONE);
        countdownMapView = new TextView(ctx);
        countdownMapView.setTextColor(Color.WHITE);
        countdownMapView.setTextSize(22);
        countdownMapView.setTypeface(Typeface.DEFAULT_BOLD);
        countdownMapView.setGravity(Gravity.CENTER);
        countdownMapView.setPadding(0, dp(8), 0, dp(8));
        mapPanel.addView(countdownMapView);
        mapImageView = new ImageView(ctx);
        mapImageView.setScaleType(ImageView.ScaleType.MATRIX);
        setupMapZoom(mapImageView);
        mapImageView.setBackground(rounded(Color.WHITE, 16));
        if (mapBitmap != null) {
            mapImageView.setImageBitmap(mapBitmap);
            mapImageView.post(() -> fitMapImage(mapImageView));
        }
        mapPanel.addView(mapImageView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(340)));
        TextView mapNote = new TextView(ctx);
        mapNote.setText("Rota aproximada: loja \u2192 bairro da entrega. "
                + "Endereco completo do cliente so depois de aceitar.");
        mapNote.setTextColor(Color.parseColor("#FFDFD6"));
        mapNote.setTextSize(13);
        mapNote.setGravity(Gravity.CENTER);
        mapNote.setPadding(0, dp(6), 0, 0);
        mapPanel.addView(mapNote);
        root.addView(mapPanel);

        final Button mapBtn = new Button(ctx);
        mapBtn.setText("\uD83D\uDDFA Ver no mapa");
        mapBtn.setTextColor(Color.parseColor("#1C1712"));
        mapBtn.setTextSize(19);
        mapBtn.setTypeface(Typeface.DEFAULT_BOLD);
        mapBtn.setAllCaps(false);
        mapBtn.setBackground(rounded(Color.WHITE, 16));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(58));
        mlp.topMargin = dp(12);
        root.addView(mapBtn, mlp);
        final Runnable toggleMap = () -> {
            boolean showing = mapPanel.getVisibility() == View.VISIBLE;
            mapPanel.setVisibility(showing ? View.GONE : View.VISIBLE);
            card.setVisibility(showing ? View.VISIBLE : View.GONE);
            mapBtn.setText(showing
                    ? "\uD83D\uDDFA Ver no mapa"
                    : "\u2190 Voltar");
            if (!showing && mapImageView != null) {
                mapImageView.post(() -> fitMapImage(mapImageView));
            }
        };
        mapBtn.setOnClickListener(v -> toggleMap.run());
        // deslizar a folha da chamada para baixo revela o mapa;
        // deslizar para cima volta. Botoes continuam tocaveis.
        final float[] touchStartY = {0f};
        root.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                touchStartY[0] = ev.getY();
            } else if (ev.getAction() == MotionEvent.ACTION_UP) {
                float dy = ev.getY() - touchStartY[0];
                boolean showing =
                        mapPanel.getVisibility() == View.VISIBLE;
                if (dy > dp(70) && !showing) toggleMap.run();
                else if (dy < -dp(70) && showing) toggleMap.run();
            }
            return false;
        });
        TextView hint = new TextView(ctx);
        hint.setText("Deslize para baixo para ver o mapa \u00b7 "
                + "no mapa: pince para zoom e arraste");
        hint.setTextColor(Color.parseColor("#FFDFD6"));
        hint.setTextSize(13);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(8), 0, 0);
        root.addView(hint);

        View spacer = new View(ctx);
        root.addView(spacer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        Button accept = new Button(ctx);
        accept.setText(acceptLabel);
        accept.setTextColor(Color.WHITE);
        accept.setTextSize(22);
        accept.setTypeface(Typeface.DEFAULT_BOLD);
        accept.setAllCaps(false);
        accept.setBackground(rounded(Color.parseColor("#1E9E62"), 16));
        accept.setOnClickListener(v -> onAction("accept", kind, id));
        root.addView(accept, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(72)));

        Button decline = new Button(ctx);
        decline.setText("Recusar");
        decline.setTextColor(Color.WHITE);
        decline.setTextSize(19);
        decline.setTypeface(Typeface.DEFAULT_BOLD);
        decline.setAllCaps(false);
        decline.setBackground(rounded(Color.parseColor("#AB0001"), 16));
        decline.setOnClickListener(v -> onAction("decline", kind, id));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(62));
        dlp.topMargin = dp(12);
        root.addView(decline, dlp);

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
                PixelFormat.OPAQUE);
        params.gravity = Gravity.TOP | Gravity.START;
        wm.addView(root, params);
        overlayView = root;
        tickHandler.removeCallbacks(tickRunnable);
        tickHandler.post(tickRunnable);
    }

    /** Enquadra o mini mapa inteiro (coleta e entrega visiveis). */
    private void fitMapImage(ImageView iv) {
        if (iv == null || mapBitmap == null
                || iv.getWidth() == 0 || iv.getHeight() == 0) return;
        float scale = Math.min(
                (float) iv.getWidth() / mapBitmap.getWidth(),
                (float) iv.getHeight() / mapBitmap.getHeight());
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate(
                (iv.getWidth() - mapBitmap.getWidth() * scale) / 2f,
                (iv.getHeight() - mapBitmap.getHeight() * scale) / 2f);
        iv.setImageMatrix(m);
        iv.setTag(scale);
    }

    /** Zoom com pinca + arrastar + toque duplo no mini mapa. */
    private void setupMapZoom(final ImageView iv) {
        final Matrix matrix = new Matrix();
        final PointF last = new PointF();
        final boolean[] dragging = {false};
        final ScaleGestureDetector scaleDetector =
                new ScaleGestureDetector(getContext(),
                        new ScaleGestureDetector
                                .SimpleOnScaleGestureListener() {
                            @Override
                            public boolean onScale(
                                    ScaleGestureDetector detector) {
                                float[] values = new float[9];
                                matrix.getValues(values);
                                float cur = values[Matrix.MSCALE_X];
                                float factor = detector.getScaleFactor();
                                float next = cur * factor;
                                Object tag = iv.getTag();
                                float fit = tag instanceof Float
                                        ? (Float) tag : 0.5f;
                                if (next < fit) factor = fit / cur;
                                if (next > fit * 6f) {
                                    factor = (fit * 6f) / cur;
                                }
                                matrix.postScale(factor, factor,
                                        detector.getFocusX(),
                                        detector.getFocusY());
                                iv.setImageMatrix(matrix);
                                return true;
                            }
                        });
        final GestureDetector tapDetector = new GestureDetector(
                getContext(),
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDoubleTap(MotionEvent e) {
                        float[] values = new float[9];
                        matrix.getValues(values);
                        Object tag = iv.getTag();
                        float fit = tag instanceof Float
                                ? (Float) tag : 0.5f;
                        if (values[Matrix.MSCALE_X] > fit * 1.2f) {
                            fitMapImage(iv);
                            matrix.set(iv.getImageMatrix());
                        } else {
                            matrix.postScale(2.2f, 2.2f,
                                    e.getX(), e.getY());
                            iv.setImageMatrix(matrix);
                        }
                        return true;
                    }
                });
        iv.setOnTouchListener((v, ev) -> {
            if (iv.getImageMatrix() != null
                    && !dragging[0]
                    && ev.getAction() == MotionEvent.ACTION_DOWN) {
                matrix.set(iv.getImageMatrix());
            }
            scaleDetector.onTouchEvent(ev);
            tapDetector.onTouchEvent(ev);
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    last.set(ev.getX(), ev.getY());
                    dragging[0] = true;
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    dragging[0] = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (dragging[0] && !scaleDetector.isInProgress()) {
                        matrix.postTranslate(
                                ev.getX() - last.x, ev.getY() - last.y);
                        iv.setImageMatrix(matrix);
                        last.set(ev.getX(), ev.getY());
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging[0] = false;
                    break;
            }
            return true;
        });
    }

    private void hideWindow() {
        if (overlayView == null) return;
        try {
            WindowManager wm = (WindowManager) getContext()
                    .getSystemService(Context.WINDOW_SERVICE);
            if (wm != null) wm.removeView(overlayView);
        } catch (Exception ignored) {}
        overlayView = null;
        tickHandler.removeCallbacks(tickRunnable);
        mapImageView = null;
        countdownView = null;
        countdownMapView = null;
    }

    private void onAction(String action, String kind, String id) {
        hideWindow();
        stopRinging();
        pendingAction = action;
        pendingKind = kind;
        pendingId = id;
        pendingAt = System.currentTimeMillis();
        // traz o Vapt-vupt para a frente: a tela confirma o aceite
        // ou a recusa pelo mesmo caminho da chamada interna
        try {
            Intent intent = new Intent(getContext(), MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            getContext().startActivity(intent);
        } catch (Exception ignored) {}
        JSObject data = new JSObject();
        data.put("action", action);
        data.put("kind", kind);
        data.put("id", id);
        notifyListeners("overlayAction", data);
    }

    @Override
    protected void handleOnDestroy() {
        // a janela e do sistema, nao da tela: nao some ao girar ou
        // ao Android recriar a activity; quem manda esconder e o JS
        super.handleOnDestroy();
    }
}
