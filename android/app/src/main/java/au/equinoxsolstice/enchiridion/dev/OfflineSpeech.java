package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.util.ArrayList;

/** One short, user-initiated session. Never delegate to a general speech activity. */
final class OfflineSpeech implements RecognitionListener {
    interface Listener {
        void status(String text);
        void complete(String words, String problem);
    }

    static final String UNAVAILABLE = "On-device speech is unavailable. Check your phone’s offline speech settings or use the keyboard.";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private SpeechRecognizer engine;
    private boolean closed;

    OfflineSpeech(Listener listener) {
        this.listener = listener;
    }

    static boolean available(Context context) {
        if (Build.VERSION.SDK_INT < 31) return false;
        try { return SpeechRecognizer.isOnDeviceRecognitionAvailable(context); }
        catch (RuntimeException unavailable) { return false; }
    }

    static Intent options() {
        // No prompt, entry, contact names or other journal information goes to the service.
        return new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
    }

    void start(Context context) {
        if (closed || engine != null) return;
        if (!available(context)) {
            finish(null, UNAVAILABLE);
            return;
        }
        try {
            // This factory is the privacy boundary. An offline preference alone can be ignored.
            engine = SpeechRecognizer.createOnDeviceSpeechRecognizer(context);
            engine.setRecognitionListener(this);
            main.postDelayed(() -> finish(null, "Dictation timed out. Tap the microphone to try again."), 60000);
            engine.startListening(options());
        } catch (RuntimeException unavailable) {
            finish(null, UNAVAILABLE);
        }
    }

    void stop() {
        if (closed || engine == null) return;
        try {
            listener.status("Finishing on this phone…");
            engine.stopListening();
        } catch (RuntimeException unavailable) {
            finish(null, UNAVAILABLE);
        }
    }

    void cancel() {
        if (closed) return;
        closed = true;
        main.removeCallbacksAndMessages(null);
        if (engine == null) return;
        try { engine.cancel(); } catch (RuntimeException ignored) { }
        try { engine.destroy(); } catch (RuntimeException ignored) { }
        engine = null;
    }

    private void finish(String words, String problem) {
        if (closed) return;
        cancel();
        listener.complete(words, problem);
    }

    @Override public void onReadyForSpeech(Bundle options) {
        if (!closed) listener.status("Listening on this phone…");
    }
    @Override public void onBeginningOfSpeech() {
        if (!closed) listener.status("Listening on this phone…");
    }
    @Override public void onEndOfSpeech() {
        if (!closed) listener.status("Finishing on this phone…");
    }
    @Override public void onResults(Bundle results) {
        if (closed) return;
        String first = null;
        try {
            ArrayList<String> choices = results == null ? null : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (choices != null && !choices.isEmpty()) first = choices.get(0);
        } catch (RuntimeException invalid) { /* Leave the field unchanged. */ }
        if (first == null || first.trim().isEmpty()) onError(SpeechRecognizer.ERROR_NO_MATCH);
        else finish(first, null);
    }
    @Override public void onError(int error) {
        String reason;
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                reason = "No words heard. Tap the microphone to try again."; break;
            case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED:
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
                reason = "Install offline speech for your language in Android settings, then try again."; break;
            case SpeechRecognizer.ERROR_AUDIO:
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                reason = "Check microphone access in Android settings."; break;
            default: reason = UNAVAILABLE;
        }
        finish(null, reason);
    }
    @Override public void onRmsChanged(float rms) { }
    @Override public void onBufferReceived(byte[] audio) { }
    @Override public void onPartialResults(Bundle partial) { }
    @Override public void onEvent(int type, Bundle details) { }
}
