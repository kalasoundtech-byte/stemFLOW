package id.stemstudio;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.*;
import java.io.*;
import java.nio.file.*;

public class MainActivity extends Activity {
  private ValueCallback<Uri[]> pending;
  private WebView w;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    w = new WebView(this);
    getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    w.setWebViewClient(new WebViewClient() {
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        String p = r.getUrl().getPath();
        try {
          if (p.equals("/index.html")) return new WebResourceResponse("text/html", "utf-8", getAssets().open("index.html"));
          if (p.startsWith("/stem/")) for (File f : new File(getFilesDir(), "out").listFiles())
            if (f.getName().startsWith("target_" + p.substring(6) + "_"))
              return new WebResourceResponse("audio/wav", null, new FileInputStream(f));
        } catch (Exception e) { }
        return null;
      }
    });
    w.getSettings().setJavaScriptEnabled(true);
    w.addJavascriptInterface(this, "Android");
    w.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
        if (pending != null) pending.onReceiveValue(null);
        pending = cb;
        startActivityForResult(p.createIntent(), 1);
        return true;
      }
    });
    w.loadUrl("https://app.local/index.html");
    setContentView(w);
  }

  @Override protected void onActivityResult(int req, int res, Intent data) {
    if (req == 1 && pending != null) {
      pending.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
      pending = null;
    }
  }

  private void js(String code) { runOnUiThread(() -> w.evaluateJavascript(code, null)); }

  @JavascriptInterface public void split(String base64) {
    new Thread(() -> {
      try {
        File in = new File(getFilesDir(), "in.wav"), model = new File(getFilesDir(), "model.bin"), out = new File(getFilesDir(), "out");
        try (OutputStream o = new FileOutputStream(in)) { o.write(Base64.decode(base64, Base64.DEFAULT)); }
        if (!model.exists()) {
          File tmp = new File(getFilesDir(), "model.tmp");
          try (InputStream i = getAssets().open("model.bin")) { Files.copy(i, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING); }
          tmp.renameTo(model);
        }
        out.mkdirs();
        for (File f : out.listFiles()) f.delete();
        Process proc = new ProcessBuilder(getApplicationInfo().nativeLibraryDir + "/libdemucs.so",
            model.getPath(), in.getPath(), out.getPath()).redirectErrorStream(true).start();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
          String line;
          while ((line = r.readLine()) != null)
            js("document.getElementById('info').textContent=" + org.json.JSONObject.quote("Memproses, jangan tutup app. " + line));
        }
        int code = proc.waitFor();
        js(code == 0 ? "done()" : "fail('Split gagal, kode " + code + "')");
      } catch (Exception | OutOfMemoryError e) { js("fail(" + org.json.JSONObject.quote("Split gagal: " + e) + ")"); }
    }).start();
  }

  @JavascriptInterface public boolean save(String base64) {
    try {
      ContentValues v = new ContentValues();
      v.put(MediaStore.MediaColumns.DISPLAY_NAME, "master-" + System.currentTimeMillis() + ".wav");
      v.put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav");
      Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
      try (OutputStream o = getContentResolver().openOutputStream(u)) {
        o.write(Base64.decode(base64, Base64.DEFAULT));
      }
      return true;
    } catch (Exception e) { return false; }
  }
}
