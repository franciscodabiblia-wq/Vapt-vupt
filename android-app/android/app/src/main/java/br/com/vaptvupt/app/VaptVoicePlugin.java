package br.com.vaptvupt.app;

import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.util.Locale;

/**
 * Voz nativa do Vapt-vupt (1.8.81): a voz do navegador dentro do
 * app instalado costuma nao sair. Este plugin fala pelo motor de
 * voz do Android (pt-BR) para navegacao, chamada e socorro.
 * Se o aparelho nao tiver voz, rejeita e a tela avisa honesto.
 */
@CapacitorPlugin(name = "VaptVoice")
public class VaptVoicePlugin extends Plugin {

    private TextToSpeech tts;
    private boolean ready = false;
    private boolean failed = false;
    private PluginCall pendingCall;
    private String pendingText;
    private float pendingRate = 1.0f;
    private boolean pendingFlush = true;

    @Override
    public void load() {
        tts = new TextToSpeech(getContext(), status -> {
            if (status == TextToSpeech.SUCCESS) {
                int lang = tts.setLanguage(new Locale("pt", "BR"));
                if (lang == TextToSpeech.LANG_MISSING_DATA
                        || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                    failed = true;
                    rejectPending("sem-voz-pt");
                    return;
                }
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {}
                    @Override public void onDone(String id) {}
                    @Override public void onError(String id) {}
                });
                ready = true;
                if (pendingCall != null) {
                    PluginCall call = pendingCall;
                    String text = pendingText;
                    float rate = pendingRate;
                    boolean flush = pendingFlush;
                    pendingCall = null;
                    speakNow(call, text, rate, flush);
                }
            } else {
                failed = true;
                rejectPending("sem-voz");
            }
        });
    }

    private void rejectPending(String code) {
        if (pendingCall != null) {
            pendingCall.reject(code);
            pendingCall = null;
        }
    }

    private void speakNow(PluginCall call, String text, float rate, boolean flush) {
        try {
            tts.setSpeechRate(rate > 0 ? rate : 1.0f);
            int mode = flush ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
            int r = tts.speak(text, mode, null, "vapt-voice");
            if (r == TextToSpeech.SUCCESS) {
                call.resolve();
            } else {
                call.reject("sem-voz");
            }
        } catch (Exception e) {
            call.reject("sem-voz");
        }
    }

    @PluginMethod
    public void speak(PluginCall call) {
        String text = call.getString("text", "");
        if (text == null || text.trim().isEmpty()) {
            call.resolve();
            return;
        }
        float rate = 1.0f;
        try {
            Double r = call.getDouble("rate");
            if (r != null && r > 0) rate = r.floatValue();
        } catch (Exception ignored) {}
        boolean flush = true;
        try {
            Boolean f = call.getBoolean("flush");
            if (f != null) flush = f;
        } catch (Exception ignored) {}
        if (failed) {
            call.reject("sem-voz");
            return;
        }
        if (!ready) {
            // motor ainda ligando: guarda a ultima fala e fala ao ficar pronto
            rejectPending("substituida");
            pendingCall = call;
            pendingText = text;
            pendingRate = rate;
            pendingFlush = flush;
            return;
        }
        speakNow(call, text, rate, flush);
    }

    @PluginMethod
    public void stop(PluginCall call) {
        try {
            if (tts != null) tts.stop();
        } catch (Exception ignored) {}
        call.resolve();
    }

    @Override
    protected void handleOnDestroy() {
        try {
            if (tts != null) {
                tts.stop();
                tts.shutdown();
            }
        } catch (Exception ignored) {}
        super.handleOnDestroy();
    }
}
