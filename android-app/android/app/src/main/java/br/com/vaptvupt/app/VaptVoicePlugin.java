package br.com.vaptvupt.app;

import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Voz nativa do Vapt-vupt: fala pelo motor de voz do Android
 * (pt-BR) para navegacao, chamada e socorro. Desde a 1.8.164
 * recebe tambem a voz escolhida, o tom e a velocidade da
 * caixinha "Voz do trajeto". Sem voz no aparelho, rejeita e a
 * tela avisa honesto.
 */
@CapacitorPlugin(name = "VaptVoice")
public class VaptVoicePlugin extends Plugin {

    private TextToSpeech tts;
    private boolean ready = false;
    private boolean failed = false;
    private PluginCall pendingCall;
    private String pendingText;
    private float pendingRate = 1.0f;
    private float pendingPitch = 1.0f;
    private String pendingVoiceURI = "";
    private String pendingVoiceName = "";
    private String pendingGender = "";
    private boolean pendingFlush = true;
    private final List<PluginCall> pendingVoiceCalls = new ArrayList<>();

    @Override
    public void load() {
        tts = new TextToSpeech(getContext(), status -> {
            if (status == TextToSpeech.SUCCESS) {
                int lang = tts.setLanguage(new Locale("pt", "BR"));
                if (lang == TextToSpeech.LANG_MISSING_DATA
                        || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                    failed = true;
                    rejectPending("sem-voz-pt");
                    rejectPendingVoices("sem-voz-pt");
                    return;
                }
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {}
                    @Override public void onDone(String id) {}
                    @Override public void onError(String id) {}
                });
                ready = true;
                List<PluginCall> voiceCalls = new ArrayList<>(pendingVoiceCalls);
                pendingVoiceCalls.clear();
                for (PluginCall call : voiceCalls) resolveVoices(call);
                if (pendingCall != null) {
                    PluginCall call = pendingCall;
                    String text = pendingText;
                    float rate = pendingRate;
                    float pitch = pendingPitch;
                    String uri = pendingVoiceURI;
                    String name = pendingVoiceName;
                    String gender = pendingGender;
                    boolean flush = pendingFlush;
                    pendingCall = null;
                    speakNow(call, text, rate, pitch, uri, name, gender, flush);
                }
            } else {
                failed = true;
                rejectPending("sem-voz");
                rejectPendingVoices("sem-voz");
            }
        });
    }

    private void rejectPending(String code) {
        if (pendingCall != null) {
            pendingCall.reject(code);
            pendingCall = null;
        }
    }

    private void rejectPendingVoices(String code) {
        for (PluginCall call : pendingVoiceCalls) call.reject(code);
        pendingVoiceCalls.clear();
    }

    private static String norm(String value) {
        if (value == null) return "";
        String n = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT).trim();
    }

    private static String genderOf(Voice voice) {
        StringBuilder text = new StringBuilder(voice.getName());
        try {
            Set<String> features = voice.getFeatures();
            if (features != null) {
                for (String feature : features) text.append(' ').append(feature);
            }
        } catch (Exception ignored) {}
        String t = norm(text.toString());
        if (t.matches(".*(female|feminina|mulher|maria|francisca|luciana|vitoria|camila|fernanda|juliana|#female|_female|-female).*")) {
            return "female";
        }
        if (t.matches(".*(male|masculina|homem|daniel|ricardo|antonio|felipe|carlos|rafael|#male|_male|-male).*")) {
            return "male";
        }
        return "";
    }

    private List<Voice> portugueseVoices() {
        List<Voice> out = new ArrayList<>();
        try {
            Set<Voice> voices = tts.getVoices();
            if (voices == null) return out;
            for (Voice voice : voices) {
                Locale locale = voice.getLocale();
                if (locale != null && "pt".equalsIgnoreCase(locale.getLanguage())) {
                    out.add(voice);
                }
            }
        } catch (Exception ignored) {}
        boolean hasBrazil = false;
        for (Voice voice : out) {
            if ("BR".equalsIgnoreCase(voice.getLocale().getCountry())) {
                hasBrazil = true;
                break;
            }
        }
        if (hasBrazil) {
            List<Voice> brazil = new ArrayList<>();
            for (Voice voice : out) {
                if ("BR".equalsIgnoreCase(voice.getLocale().getCountry())) {
                    brazil.add(voice);
                }
            }
            out = brazil;
        }
        Voice defaultVoice = null;
        try { defaultVoice = tts.getDefaultVoice(); } catch (Exception ignored) {}
        final Voice def = defaultVoice;
        Collections.sort(out, new Comparator<Voice>() {
            @Override public int compare(Voice a, Voice b) {
                int scoreA = (def != null && def.getName().equals(a.getName()) ? 4 : 0)
                        + (!a.isNetworkConnectionRequired() ? 2 : 0);
                int scoreB = (def != null && def.getName().equals(b.getName()) ? 4 : 0)
                        + (!b.isNetworkConnectionRequired() ? 2 : 0);
                if (scoreA != scoreB) return scoreB - scoreA;
                if (a.getQuality() != b.getQuality()) {
                    return b.getQuality() - a.getQuality();
                }
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        return out;
    }

    private Voice pickVoice(String voiceURI, String voiceName, String gender) {
        List<Voice> voices = portugueseVoices();
        if (voices.isEmpty()) return null;
        String wantedURI = norm(voiceURI);
        String wantedName = norm(voiceName);
        for (Voice voice : voices) {
            String name = norm(voice.getName());
            if ((!wantedURI.isEmpty() && name.equals(wantedURI))
                    || (!wantedName.isEmpty() && name.equals(wantedName))) {
                return voice;
            }
        }
        for (Voice voice : voices) {
            String name = norm(voice.getName());
            if ((!wantedURI.isEmpty() && (name.contains(wantedURI)
                    || wantedURI.contains(name)))
                    || (!wantedName.isEmpty() && (name.contains(wantedName)
                    || wantedName.contains(name)))) {
                return voice;
            }
        }
        if ("female".equals(gender) || "male".equals(gender)) {
            for (Voice voice : voices) {
                if (gender.equals(genderOf(voice))) return voice;
            }
        }
        return voices.get(0);
    }

    private void resolveVoices(PluginCall call) {
        try {
            Voice defaultVoice = null;
            try { defaultVoice = tts.getDefaultVoice(); } catch (Exception ignored) {}
            JSArray array = new JSArray();
            for (Voice voice : portugueseVoices()) {
                Locale locale = voice.getLocale();
                String lang = locale.getLanguage();
                if (locale.getCountry() != null && !locale.getCountry().isEmpty()) {
                    lang += "-" + locale.getCountry();
                }
                JSObject item = new JSObject();
                item.put("name", voice.getName());
                item.put("voiceURI", voice.getName());
                item.put("lang", lang);
                item.put("gender", genderOf(voice));
                item.put("default", defaultVoice != null
                        && defaultVoice.getName().equals(voice.getName()));
                item.put("localService", !voice.isNetworkConnectionRequired());
                array.put(item);
            }
            JSObject result = new JSObject();
            result.put("voices", array);
            call.resolve(result);
        } catch (Exception e) {
            call.reject("sem-voz");
        }
    }

    @PluginMethod
    public void getVoices(PluginCall call) {
        if (failed) {
            call.reject("sem-voz");
            return;
        }
        if (!ready) {
            pendingVoiceCalls.add(call);
            return;
        }
        resolveVoices(call);
    }

    private void speakNow(PluginCall call, String text, float rate, float pitch,
                          String voiceURI, String voiceName, String gender,
                          boolean flush) {
        try {
            Voice voice = pickVoice(voiceURI, voiceName, gender);
            if (voice != null) {
                tts.setVoice(voice);
            } else {
                tts.setLanguage(new Locale("pt", "BR"));
            }
            float safeRate = rate > 0 ? Math.max(0.5f, Math.min(1.5f, rate)) : 1.0f;
            float safePitch = pitch > 0 ? Math.max(0.5f, Math.min(2.0f, pitch)) : 1.0f;
            tts.setSpeechRate(safeRate);
            tts.setPitch(safePitch);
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
        float pitch = 1.0f;
        try {
            Double r = call.getDouble("rate");
            if (r != null && r > 0) rate = r.floatValue();
        } catch (Exception ignored) {}
        try {
            Double p = call.getDouble("pitch");
            if (p != null && p > 0) pitch = p.floatValue();
        } catch (Exception ignored) {}
        String voiceURI = call.getString("voiceURI", "");
        String voiceName = call.getString("voiceName", "");
        String gender = call.getString("gender", "");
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
            rejectPending("substituida");
            pendingCall = call;
            pendingText = text;
            pendingRate = rate;
            pendingPitch = pitch;
            pendingVoiceURI = voiceURI == null ? "" : voiceURI;
            pendingVoiceName = voiceName == null ? "" : voiceName;
            pendingGender = gender == null ? "" : gender;
            pendingFlush = flush;
            return;
        }
        speakNow(call, text, rate, pitch,
                voiceURI == null ? "" : voiceURI,
                voiceName == null ? "" : voiceName,
                gender == null ? "" : gender, flush);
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
