package id.terjemah.app;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.GZIPInputStream;

public class MainActivity extends Activity {
    static { System.loadLibrary("terjemah"); }
    private native String nativeInit(String dir);
    private native String nativeTranslate(String src, String tgt, String text, boolean html, int beam);

    private static final String BASE =
        "https://raw.githubusercontent.com/dkaraush/tinytranslate/main/models/";
    private static final String[] LANGS = {
        "af","am","ar","as","az","ba","be","bg","bn","bs","ca","cs","cy","da","de","el","en",
        "es","et","fa","fi","fr","gl","gu","he","hi","hr","hu","hy","id","is","it","ja","jv",
        "ka","kk","km","kn","ko","ku","ky","lo","lt","lv","mk","ml","mn","mr","ms","mt","my",
        "ne","nl","no","or","pa","pl","ps","pt","ro","ru","si","sk","sl","so","sq","sr","sv",
        "ta","te","tg","th","tk","tl","tr","tt","uk","ur","uz","vi","yue","zh"
    };

    private TextView status, output;
    private EditText input;
    private Spinner srcSpin, tgtSpin;
    private CheckBox htmlBox, greedyBox;
    private volatile boolean coreReady = false;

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
        s.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, LANGS));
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

    /** Download one pack if missing. Returns true if present afterwards. */
    private boolean ensurePack(String name) throws Exception {
        File out = new File(modelsDir(), name + ".ttpack");
        if (out.exists() && out.length() > 0) return true;
        setStatus("Downloading " + name + ".ttpack.gz …");
        HttpURLConnection conn = (HttpURLConnection) new URL(BASE + name + ".ttpack.gz").openConnection();
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(120000);
        if (conn.getResponseCode() != 200)
            throw new Exception(name + ": HTTP " + conn.getResponseCode());
        long total = conn.getContentLengthLong();
        InputStream raw = conn.getInputStream();
        File gzTmp = new File(modelsDir(), name + ".gz.part");
        FileOutputStream fos = new FileOutputStream(gzTmp);
        byte[] buf = new byte[65536];
        long done = 0;
        int n;
        while ((n = raw.read(buf)) > 0) {
            fos.write(buf, 0, n);
            done += n;
            if (total > 0 && done % (1024 * 1024) < 65536)
                setStatus("Downloading " + name + " … " + (done * 100 / total) + "%");
        }
        fos.close(); raw.close(); conn.disconnect();
        setStatus("Unpacking " + name + " …");
        InputStream in = new GZIPInputStream(new java.io.FileInputStream(gzTmp));
        File tmp = new File(modelsDir(), name + ".ttpack.part");
        FileOutputStream outFos = new FileOutputStream(tmp);
        while ((n = in.read(buf)) > 0) outFos.write(buf, 0, n);
        outFos.close(); in.close();
        gzTmp.delete();
        if (!tmp.renameTo(out)) throw new Exception("rename failed for " + name);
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
                    long t1 = System.currentTimeMillis();
                    final String res = nativeTranslate(src, tgt, text, html, beam);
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
}
