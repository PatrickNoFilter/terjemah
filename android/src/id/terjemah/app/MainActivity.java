package id.terjemah.app;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.GZIPInputStream;

public class MainActivity extends Activity {
    static { System.loadLibrary("terjemah"); System.loadLibrary("asr"); }
    private native String nativeInit(String dir);
    private native String nativeTranslate(String src, String tgt, String text, boolean html, int beam);
    // tinyasr streaming
    private native String nativeLoad(String modelPath, String vadPath, int threads);
    private native String nativeStart(String lang, int beam);
    private native String nativePush(float[] pcm, int n);
    private native String nativeFinish();

    private static final String ASR_BASE =
        "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/";
    /** Speech pack per language (tinyasr groups languages into ~30 MiB packs). */
    private static String asrPack(String lang) {
        switch (lang) {
            case "id": case "ms": return "id-ms";
            case "en": case "es": case "it": case "pt": return "en-es-it-pt";
            case "fr": case "de": return "fr-de";
            case "ru": case "uk": return "en-ru-uk";
            case "bg": case "sr": case "hr": case "bs": case "sl": case "mk": return "bg-sr-hr-bs-sl-mk";
            case "gu": case "pa": case "si": case "or": case "as": return "gu-bn-pa-si-or-as";
            case "hi": case "mr": case "ur": return "hi-mr-ur";
            case "hu": case "fi": case "et": return "hu-fi-et";
            case "ka": case "hy": return "ka-hy";
            case "kk": case "ky": return "kk-ky";
            case "lt": case "lv": return "lt-lv";
            case "nl": case "sv": case "no": case "da": case "is": case "af": return "nl-sv-no-da-is-af";
            case "pl": case "cs": case "sk": return "pl-cs-sk";
            case "ro": case "sq": return "ro-sq";
            case "ta": case "te": case "kn": case "ml": return "ta-te-kn-ml";
            case "th": case "lo": return "th-lo";
            case "tr": case "az": return "tr-az";
            case "tt": case "ba": return "tt-ba";
            case "am": case "ar": case "be": case "bn": case "el": case "fa": case "he":
            case "ja": case "ko": case "ku": case "mn": case "my": case "tg": case "tk":
            case "uz": case "vi": case "yue": case "zh": return lang;
            default: return null; // e.g. jv: no speech pack
        }
    }

    private static final String BASE =
        "https://raw.githubusercontent.com/dkaraush/tinytranslate/main/models/";
    // Sorted by display name; LANGS[i] is the pack code for LANG_NAMES[i].
    private static final String[] LANGS = {
        "af","sq","am","ar","hy","as","az","ba",
        "be","bn","bs","bg","my","yue","ca","zh",
        "hr","cs","da","nl","en","et","fi","fr",
        "gl","ka","de","el","gu","he","hi","hu",
        "is","id","it","ja","jv","kn","kk","km",
        "ko","ku","ky","lo","lv","lt","mk","ms",
        "ml","mt","mr","mn","ne","no","or","ps",
        "fa","pl","pt","pa","ro","ru","sr","si",
        "sk","sl","so","es","sv","tl","tg","ta",
        "tt","te","th","tr","tk","uk","ur","uz",
        "vi","cy"
    };
    private static final String[] LANG_NAMES = {
        "Afrikaans","Albanian","Amharic","Arabic","Armenian","Assamese","Azerbaijani","Bashkir",
        "Belarusian","Bengali","Bosnian","Bulgarian","Burmese","Cantonese","Catalan","Chinese",
        "Croatian","Czech","Danish","Dutch","English","Estonian","Finnish","French",
        "Galician","Georgian","German","Greek","Gujarati","Hebrew","Hindi","Hungarian",
        "Icelandic","Indonesian","Italian","Japanese","Javanese","Kannada","Kazakh","Khmer",
        "Korean","Kurdish","Kyrgyz","Lao","Latvian","Lithuanian","Macedonian","Malay",
        "Malayalam","Maltese","Marathi","Mongolian","Nepali","Norwegian","Odia","Pashto",
        "Persian","Polish","Portuguese","Punjabi","Romanian","Russian","Serbian","Sinhala",
        "Slovak","Slovenian","Somali","Spanish","Swedish","Tagalog","Tajik","Tamil",
        "Tatar","Telugu","Thai","Turkish","Turkmen","Ukrainian","Urdu","Uzbek",
        "Vietnamese","Welsh"
    };

    private TextView status, output, transcriptView;
    private EditText input;
    private Spinner srcSpin, tgtSpin;
    private CheckBox htmlBox, greedyBox;
    private Button recordBtn;
    private volatile boolean coreReady = false, recording = false;
    private volatile String asrLoadedPack = null;
    private final StringBuilder committed = new StringBuilder();
    private volatile String partial = "";
    private volatile String lastQueued = "", pendingText = null;
    private volatile long lastPartialQueueMs = 0;
    private volatile boolean translating = false;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 32, 32, 32);

        status = new TextView(this);
        status.setText("No languages bundled. Pick a pair — packs download on first use, then offline.");
        root.addView(status);

        LinearLayout row = new LinearLayout(this);
        srcSpin = spinner(); srcSpin.setSelection(indexOf("en"));
        tgtSpin = spinner(); tgtSpin.setSelection(indexOf("id"));
        TextView arrow = new TextView(this); arrow.setText("  →  ");
        Button swap = new Button(this); swap.setText("⇄");
        swap.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int a = srcSpin.getSelectedItemPosition();
                srcSpin.setSelection(tgtSpin.getSelectedItemPosition());
                tgtSpin.setSelection(a);
            }
        });
        row.addView(srcSpin); row.addView(arrow); row.addView(tgtSpin); row.addView(swap);
        root.addView(row);

        input = new EditText(this);
        input.setHint("Text…");
        input.setMinLines(3);
        input.setText("The library in Cebongan opens at eight in the morning, and residents can borrow books for free.");
        root.addView(input);

        LinearLayout opts = new LinearLayout(this);
        htmlBox = new CheckBox(this); htmlBox.setText("HTML");
        greedyBox = new CheckBox(this); greedyBox.setText("Greedy (fast)");
        opts.addView(htmlBox); opts.addView(greedyBox);
        root.addView(opts);

        Button go = new Button(this);
        go.setText("Translate");
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { translate(); }
        });
        root.addView(go);

        recordBtn = new Button(this);
        recordBtn.setText("● Live translate (speak source language)");
        recordBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleRecord(); }
        });
        root.addView(recordBtn);

        transcriptView = new TextView(this);
        transcriptView.setTextIsSelectable(true);
        transcriptView.setPadding(0, 16, 0, 0);
        root.addView(transcriptView);

        output = new TextView(this);
        output.setTextIsSelectable(true);
        output.setTextSize(18);
        output.setPadding(0, 24, 0, 0);
        root.addView(output);

        TextView footer = new TextView(this);
        footer.setText("\nterjemah — tinytranslate by dkaraush, Apache-2.0. " +
            "First pair ≈45 MiB download, each extra language ≈10 MiB. Translation is offline.");
        footer.setTextSize(11);
        root.addView(footer);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);
    }

    private Spinner spinner() {
        Spinner s = new Spinner(this);
        String[] display = new String[LANGS.length];
        for (int i = 0; i < LANGS.length; i++) display[i] = LANG_NAMES[i] + " (" + LANGS[i] + ")";
        s.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, display));
        return s;
    }

    private int indexOf(String code) {
        for (int i = 0; i < LANGS.length; i++) if (LANGS[i].equals(code)) return i;
        return 0;
    }

    private File modelsDir() {
        File dir = new File(getFilesDir(), "models");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private void setStatus(final String s) {
        runOnUiThread(new Runnable() {
            @Override public void run() { status.setText(s); }
        });
    }

    private boolean ensurePack(String name) throws Exception {
        return ensureGz(BASE + name + ".ttpack.gz", name + ".ttpack", name);
    }

    /** Download+gunzip one file if missing. */
    private boolean ensureGz(String url, String fileName, String label) throws Exception {
        File out = new File(modelsDir(), fileName);
        if (out.exists() && out.length() > 0) return true;
        setStatus("Downloading " + label + " …");
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(120000);
        if (conn.getResponseCode() != 200)
            throw new Exception(label + ": HTTP " + conn.getResponseCode());
        long total = conn.getContentLengthLong();
        InputStream raw = conn.getInputStream();
        File gzTmp = new File(modelsDir(), fileName + ".gz.part");
        FileOutputStream fos = new FileOutputStream(gzTmp);
        byte[] buf = new byte[65536];
        long done = 0;
        int n;
        while ((n = raw.read(buf)) > 0) {
            fos.write(buf, 0, n);
            done += n;
            if (total > 0 && done % (1024 * 1024) < 65536)
                setStatus("Downloading " + label + " … " + (done * 100 / total) + "%");
        }
        fos.close(); raw.close(); conn.disconnect();
        setStatus("Unpacking " + label + " …");
        InputStream in = new GZIPInputStream(new java.io.FileInputStream(gzTmp));
        File tmp = new File(modelsDir(), fileName + ".part");
        FileOutputStream outFos = new FileOutputStream(tmp);
        while ((n = in.read(buf)) > 0) outFos.write(buf, 0, n);
        outFos.close(); in.close();
        gzTmp.delete();
        if (!tmp.renameTo(out)) throw new Exception("rename failed for " + label);
        return true;
    }

    private void translate() {
        final String src = LANGS[srcSpin.getSelectedItemPosition()];
        final String tgt = LANGS[tgtSpin.getSelectedItemPosition()];
        final String text = input.getText().toString();
        final boolean html = htmlBox.isChecked();
        final int beam = greedyBox.isChecked() ? 1 : 4;
        if (src.equals(tgt)) { output.setText(text); return; }
        output.setText("…");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    long t0 = System.currentTimeMillis();
                    long t1 = System.currentTimeMillis();
                    final String res = doTranslate(src, tgt, text, html, beam);
                    final long ms = System.currentTimeMillis() - t1;
                    final long totalMs = System.currentTimeMillis() - t0;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            output.setText(res + "\n\n— translate " + ms + " ms (total " + totalMs + " ms)");
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() { output.setText("ERROR: " + e.getMessage()); }
                    });
                }
            }
        }).start();
    }

    private String doTranslate(String src, String tgt, String text, boolean html, int beam) throws Exception {
        ensurePack("core");
        ensurePack(src);
        ensurePack(src + "_in");
        ensurePack(tgt);
        ensurePack(tgt + "_out");
        if (!coreReady) {
            String msg = nativeInit(modelsDir().getAbsolutePath());
            if (!msg.startsWith("core loaded")) throw new Exception(msg);
            coreReady = true;
        }
        setStatus(src + " → " + tgt + " ready (offline)");
        if (html || text.length() <= 280)
            return guardRepetition(nativeTranslate(src, tgt, text, html, beam));
        // Long input degenerates into repetition loops; translate per sentence.
        StringBuilder out = new StringBuilder();
        for (String sentence : text.split("(?<=[.!?。！？])\\s+")) {
            if (sentence.trim().length() == 0) continue;
            if (out.length() > 0) out.append(' ');
            out.append(guardRepetition(nativeTranslate(src, tgt, sentence, false, beam)));
        }
        return out.toString();
    }

    // ---------- live translation (tinyasr streaming) ----------

    private void toggleRecord() {
        if (recording) { recording = false; return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        final String src = LANGS[srcSpin.getSelectedItemPosition()];
        if (asrPack(src) == null) {
            status.setText("No speech pack for '" + src + "' (tinyasr has no " + src + " model). Pick another source.");
            return;
        }
        synchronized (committed) { committed.setLength(0); }
        partial = ""; lastQueued = "";
        recording = true;
        recordBtn.setText("■ Stop");
        transcriptView.setText("Preparing speech model…");
        output.setText("");
        new Thread(new Runnable() {
            @Override public void run() { recordLoop(src); }
        }).start();
    }

    private void recordLoop(String src) {
        try {
            String pack = asrPack(src);
            ensureGz(ASR_BASE + pack + ".tzf.gz", pack + ".tzf", pack + " speech pack (~30 MiB)");
            ensureGz(ASR_BASE + "silero_vad.onnx.gz", "silero_vad.onnx", "VAD");
            if (!pack.equals(asrLoadedPack)) {
                String msg = nativeLoad(new File(modelsDir(), pack + ".tzf").getAbsolutePath(),
                        new File(modelsDir(), "silero_vad.onnx").getAbsolutePath(), 4);
                if (msg.startsWith("ERROR")) throw new Exception(msg);
                asrLoadedPack = pack;
                setStatus("ASR " + msg);
            }
            String started = nativeStart(src, 4);
            if (!"OK".equals(started)) throw new Exception(started);
        } catch (final Exception e) {
            recording = false;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    recordBtn.setText("● Live translate (speak source language)");
                    transcriptView.setText("ERROR: " + e.getMessage());
                }
            });
            return;
        }
        runOnUiThread(new Runnable() {
            @Override public void run() { transcriptView.setText("Listening…"); }
        });
        int minBuf = AudioRecord.getMinBufferSize(16000,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT);
        AudioRecord rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                16000, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_FLOAT, Math.max(minBuf, 1600 * 4 * 4));
        float[] buf = new float[1600];
        try {
            rec.startRecording();
            while (recording) {
                int n = rec.read(buf, 0, buf.length, AudioRecord.READ_BLOCKING);
                if (n > 0) handleEvents(nativePush(buf, n), src);
            }
        } catch (Exception ignored) {
        } finally {
            try { rec.stop(); } catch (Exception ignored) {}
            rec.release();
            handleEvents(nativeFinish(), src);
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    recordBtn.setText("● Live translate (speak source language)");
                }
            });
            String full;
            synchronized (committed) { full = committed.toString(); }
            if (full.trim().length() > 0) queueTranslate(src, clean(full), true);
        }
    }

    private void handleEvents(String json, String src) {
        if (json == null || json.length() <= 2) return;
        boolean changed = false;
        try {
            JSONArray events = new JSONArray(json);
            for (int i = 0; i < events.length(); i++) {
                JSONObject ev = events.getJSONObject(i);
                String type = ev.optString("type");
                if ("commit".equals(type)) {
                    synchronized (committed) { appendWords(committed, ev.optJSONArray("words"), src); }
                    partial = ""; changed = true;
                } else if ("replace".equals(type)) {
                    synchronized (committed) {
                        committed.setLength(0);
                        appendWords(committed, ev.optJSONArray("words"), src);
                    }
                    partial = ""; changed = true;
                } else if ("partial".equals(type)) {
                    StringBuilder sb = new StringBuilder();
                    appendWords(sb, ev.optJSONArray("open"), src);
                    appendWords(sb, ev.optJSONArray("tail"), src);
                    partial = sb.toString();
                }
            }
        } catch (Exception ignored) {}
        renderTranscript();
        if (changed) {
            String full;
            synchronized (committed) { full = committed.toString(); }
            if (full.trim().length() > 0) queueTranslate(src, clean(full), false);
        } else if (partial.trim().length() > 0) {
            // Live-translate the unstable tail too (throttled): waiting for a
            // commit can leave a long sentence untranslated for many seconds.
            long now = System.currentTimeMillis();
            if (now - lastPartialQueueMs >= 800) {
                lastPartialQueueMs = now;
                String full;
                synchronized (committed) { full = committed.toString(); }
                queueTranslate(src, clean(full + " " + partial), false);
            }
        }
    }

    private void appendWords(StringBuilder sb, JSONArray words, String lang) throws Exception {
        if (words == null) return;
        // Syllable/character-token languages: ASR emits one token per
        // syllable; joining with spaces destroys translation (repetition
        // loops). Join tight; the translator handles unspaced text well.
        boolean tight = lang.equals("ko") || lang.equals("ja") || lang.equals("zh")
                || lang.equals("yue") || lang.equals("th") || lang.equals("lo")
                || lang.equals("my") || lang.equals("km");
        for (int i = 0; i < words.length(); i++) {
            String w = words.getJSONObject(i).optString("text");
            if (w.length() == 0) continue;
            if (!tight && sb.length() > 0 && !w.equals("\n") && !w.equals("\n\n")) sb.append(' ');
            sb.append(w);
            if (tight && (w.endsWith(".") || w.endsWith("!") || w.endsWith("?"))) sb.append(' ');
        }
    }

    /** Cut a degenerate repetition loop ("x, x, x, x, ...") if one starts. */
    private String guardRepetition(String s) {
        String[] w = s.split("\\s+");
        for (int n = 1; n <= 4; n++) {
            for (int i = 0; i + n * 4 <= w.length; i++) {
                boolean loop = true;
                for (int r = 1; r < 4 && loop; r++)
                    for (int k = 0; k < n; k++)
                        if (!w[i + k].equals(w[i + r * n + k])) { loop = false; break; }
                if (loop) {
                    StringBuilder sb = new StringBuilder();
                    for (int j = 0; j < i + n * 2 && j < w.length; j++) {
                        if (sb.length() > 0) sb.append(' ');
                        sb.append(w[j]);
                    }
                    return sb.toString() + " …";
                }
            }
        }
        return s;
    }

    private String clean(String s) {
        return s.replaceAll(" ([,.!?;:])", "$1").replaceAll("\\s+", " ").trim();
    }

    private void renderTranscript() {
        final SpannableStringBuilder sb = new SpannableStringBuilder();
        synchronized (committed) { sb.append(committed); }
        if (partial.length() > 0) {
            if (sb.length() > 0) sb.append(' ');
            int start = sb.length();
            sb.append(partial);
            sb.setSpan(new ForegroundColorSpan(Color.GRAY), start, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        runOnUiThread(new Runnable() {
            @Override public void run() {
                transcriptView.setText(sb.length() > 0 ? sb : "Listening…");
            }
        });
    }

    /** Latest-wins queue: stale pending text is dropped, never stacked. */
    private void queueTranslate(final String src, String text, boolean force) {
        if (text.trim().length() == 0) return;
        if (!force && text.equals(lastQueued)) return;
        lastQueued = text;
        pendingText = text;
        if (translating) return;
        translating = true;
        new Thread(new Runnable() {
            @Override public void run() {
                while (pendingText != null) {
                    String t = pendingText;
                    pendingText = null;
                    final String tgt = LANGS[tgtSpin.getSelectedItemPosition()];
                    try {
                        long t0 = System.currentTimeMillis();
                        final String res = src.equals(tgt) ? t
                                : doTranslate(src, tgt, t, false, greedyBox.isChecked() ? 1 : 4);
                        final long ms = System.currentTimeMillis() - t0;
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                output.setText(res + "\n\n— translate " + ms + " ms"
                                        + (recording ? " • live" : ""));
                            }
                        });
                    } catch (final Exception e) {
                        runOnUiThread(new Runnable() {
                            @Override public void run() { output.setText("ERROR: " + e.getMessage()); }
                        });
                    }
                }
                translating = false;
            }
        }).start();
    }
}
