package vn.temgia.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfDocument;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.print.pdf.PrintedPdfDocument;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanner;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private static final int REQ_FILE = 1001;
    private static final int REQ_OCR_CAM = 1002;
    private static final int REQ_OCR_GAL = 1003;
    private static final int REQ_CAM_PERM = 1004;

    private static final String PREF_OCR = "temgia_ocr_state";
    private static final String KEY_PENDING_ACTIVE = "pending_ocr_active";
    private static final String KEY_PENDING_FILE = "pending_ocr_file";

    private int pendingOcrId = -1;
    private File ocrPhotoFile = null;
    private volatile boolean webPageReady = false;
    private volatile String pendingOcrPayload = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            pendingOcrId = savedInstanceState.getInt("pendingOcrId", -1);
            String savedPath = savedInstanceState.getString("ocrPhotoPath", null);
            if (savedPath != null && !savedPath.isEmpty()) ocrPhotoFile = new File(savedPath);
        }
        if (Build.VERSION.SDK_INT >= 21) {
            Window w = getWindow();
            w.setStatusBarColor(Color.parseColor("#0A8048"));
        }
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                webPageReady = true;
                flushPendingOcr();
            }
        });
        // Cho phép bấm nút chọn file (nạp file khuyến mãi .xlsx hoặc ảnh)
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try {
                    startActivityForResult(Intent.createChooser(i, "Chọn file"), REQ_FILE);
                } catch (Exception e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "AndroidPrinter");
        String html = readAsset("index.html");
        // Gốc https cố định để trang nhớ được cài đặt và danh sách tem (localStorage)
        web.loadDataWithBaseURL("https://temgia.app/", html, "text/html", "utf-8", null);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("pendingOcrId", pendingOcrId);
        if (ocrPhotoFile != null) outState.putString("ocrPhotoPath", ocrPhotoFile.getAbsolutePath());
    }

    private SharedPreferences ocrPrefs() {
        return getSharedPreferences(PREF_OCR, MODE_PRIVATE);
    }

    private void savePendingOcrPref(boolean active, String path) {
        SharedPreferences.Editor ed = ocrPrefs().edit().putBoolean(KEY_PENDING_ACTIVE, active);
        if (path != null) ed.putString(KEY_PENDING_FILE, path);
        else ed.remove(KEY_PENDING_FILE);
        ed.apply();
    }

    private boolean isPendingOcrPref() {
        return ocrPrefs().getBoolean(KEY_PENDING_ACTIVE, false);
    }

    private String getPendingOcrFilePref() {
        return ocrPrefs().getString(KEY_PENDING_FILE, null);
    }

    private void deliverPendingOcr(final JSONObject o) {
        pendingOcrPayload = o.toString();
        runOnUiThread(this::flushPendingOcr);
    }

    private void flushPendingOcr() {
        final String payload = pendingOcrPayload;
        if (payload == null || !webPageReady || web == null) return;
        pendingOcrPayload = null;
        final String quoted = JSONObject.quote(payload);
        web.post(() -> web.evaluateJavascript("window.__onPendingOcr && window.__onPendingOcr(" + quoted + ")", null));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_CAM_PERM) {
            int id = pendingOcrId;
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (id > 0) launchOcrCamera(id);
            } else {
                pendingOcrId = -1;
                savePendingOcrPref(false, null);
                if (id > 0) replyError(id, "Chưa cấp quyền camera để chụp tem.");
            }
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE) {
            if (fileCb != null) fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            fileCb = null;
            return;
        }
        if (requestCode == REQ_OCR_CAM) {
            final int id = pendingOcrId;
            final boolean wasPref = isPendingOcrPref();
            final String savedPath = getPendingOcrFilePref();
            pendingOcrId = -1;
            savePendingOcrPref(false, null);
            if (id <= 0 && !wasPref) return;
            final int targetId = id > 0 ? id : -1;
            final File f = ocrPhotoFile != null ? ocrPhotoFile
                    : (savedPath != null ? new File(savedPath) : new File(getCacheDir(), "ocr_capture.jpg"));
            if (resultCode != RESULT_OK || !f.exists()) {
                replyError(targetId, "cancel");
                return;
            }
            new Thread(() -> processOcrFile(targetId, f)).start();
            return;
        }
        if (requestCode == REQ_OCR_GAL) {
            final int id = pendingOcrId;
            final boolean wasPref = isPendingOcrPref();
            pendingOcrId = -1;
            savePendingOcrPref(false, null);
            if (id <= 0 && !wasPref) return;
            final int targetId = id > 0 ? id : -1;
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                replyError(targetId, "cancel");
                return;
            }
            final Uri uri = data.getData();
            new Thread(() -> processOcrUri(targetId, uri)).start();
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    private String readAsset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "<h3>Không mở được trang in tem: " + e + "</h3>";
        }
    }

    private void replyJson(final int id, final JSONObject o) {
        if (id <= 0) {
            deliverPendingOcr(o);
            return;
        }
        final String json = JSONObject.quote(o.toString());
        web.post(() -> web.evaluateJavascript("window.__printCb && window.__printCb(" + id + "," + json + ")", null));
    }

    private void reply(final int id, final boolean ok, final String error, final int bytes) {
        try {
            JSONObject o = new JSONObject();
            o.put("ok", ok);
            if (error != null) o.put("error", error);
            if (bytes >= 0) o.put("bytes", bytes);
            replyJson(id, o);
        } catch (Exception ignored) { }
    }

    private void replyError(final int id, final String error) {
        reply(id, false, error, -1);
    }

    private void replyScan(final int id, final boolean ok, final String value, final String error) {
        try {
            JSONObject o = new JSONObject();
            o.put("ok", ok);
            if (value != null) o.put("value", value);
            if (error != null) o.put("error", error);
            replyJson(id, o);
        } catch (Exception ignored) { }
    }

    private void startScan(final int id) {
        try {
            GmsBarcodeScannerOptions opts = new GmsBarcodeScannerOptions.Builder()
                    .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
                    .build();
            GmsBarcodeScanner scanner = GmsBarcodeScanning.getClient(this, opts);
            scanner.startScan()
                    .addOnSuccessListener(barcode -> replyScan(id, true, barcode.getRawValue(), null))
                    .addOnCanceledListener(() -> replyScan(id, false, null, "cancel"))
                    .addOnFailureListener(e -> replyScan(id, false, null,
                            "trình quét chưa sẵn sàng (cần mạng lần đầu để tải bộ quét): " + e.getMessage()));
        } catch (Exception e) {
            replyScan(id, false, null, String.valueOf(e.getMessage()));
        }
    }

    private void startOcrCamera(final int id) {
        pendingOcrId = id;
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM_PERM);
            return;
        }
        launchOcrCamera(id);
    }

    private void launchOcrCamera(final int id) {
        try {
            pendingOcrId = id;
            ocrPhotoFile = new File(getCacheDir(), "ocr_capture.jpg");
            if (ocrPhotoFile.exists()) {
                try { ocrPhotoFile.delete(); } catch (Exception ignored) { }
            }
            savePendingOcrPref(true, ocrPhotoFile.getAbsolutePath());
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", ocrPhotoFile);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            if (Build.VERSION.SDK_INT >= 16) i.setClipData(ClipData.newRawUri("", uri));
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_OCR_CAM);
        } catch (Exception e) {
            pendingOcrId = -1;
            savePendingOcrPref(false, null);
            replyError(id, "Không mở được camera: " + e.getMessage());
        }
    }

    private void startOcrGallery(final int id) {
        try {
            pendingOcrId = id;
            savePendingOcrPref(true, null);
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            startActivityForResult(Intent.createChooser(i, "Chọn ảnh tem giá"), REQ_OCR_GAL);
        } catch (Exception e) {
            pendingOcrId = -1;
            savePendingOcrPref(false, null);
            replyError(id, "Không mở được thư viện ảnh: " + e.getMessage());
        }
    }

    private int readExifRotation(byte[] bytes) {
        if (Build.VERSION.SDK_INT < 24) return 0;
        try (InputStream is = new ByteArrayInputStream(bytes)) {
            ExifInterface ei = new ExifInterface(is);
            int ori = ei.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (ori == ExifInterface.ORIENTATION_ROTATE_90) return 90;
            if (ori == ExifInterface.ORIENTATION_ROTATE_180) return 180;
            if (ori == ExifInterface.ORIENTATION_ROTATE_270) return 270;
        } catch (Exception ignored) { }
        return 0;
    }

    private Bitmap decodeScaled(byte[] bytes, int maxSide) {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        int sample = 1;
        int w = opts.outWidth, h = opts.outHeight;
        while (Math.max(w / sample, h / sample) > maxSide) sample *= 2;
        BitmapFactory.Options opts2 = new BitmapFactory.Options();
        opts2.inSampleSize = sample;
        Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts2);
        if (bmp == null) return null;
        int rot = readExifRotation(bytes);
        if (rot != 0) {
            Matrix m = new Matrix();
            m.postRotate(rot);
            Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            if (rotated != bmp) bmp.recycle();
            bmp = rotated;
        }
        return bmp;
    }

    private String makePreviewDataUrl(Bitmap bmp) {
        int maxW = 720;
        Bitmap thumb = bmp;
        if (bmp.getWidth() > maxW) {
            int th = Math.max(1, Math.round(bmp.getHeight() * (maxW / (float) bmp.getWidth())));
            thumb = Bitmap.createScaledBitmap(bmp, maxW, th, true);
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        thumb.compress(Bitmap.CompressFormat.JPEG, 80, bos);
        if (thumb != bmp) thumb.recycle();
        return "data:image/jpeg;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
    }

    private byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private void processOcrFile(final int id, final File file) {
        try (InputStream in = new FileInputStream(file)) {
            byte[] bytes = readAll(in);
            processOcrBytes(id, bytes);
        } catch (Exception e) {
            replyError(id, "Không đọc được ảnh chụp: " + e.getMessage());
        } finally {
            try { file.delete(); } catch (Exception ignored) { }
        }
    }

    private void processOcrUri(final int id, final Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) { replyError(id, "Không mở được ảnh đã chọn."); return; }
            byte[] bytes = readAll(in);
            processOcrBytes(id, bytes);
        } catch (Exception e) {
            replyError(id, "Không đọc được ảnh: " + e.getMessage());
        }
    }

    private void processOcrBytes(final int id, final byte[] bytes) {
        final Bitmap bmp = decodeScaled(bytes, 2400);
        if (bmp == null) {
            replyError(id, "Định dạng ảnh không hợp lệ.");
            return;
        }
        final String previewUrl = makePreviewDataUrl(bmp);
        final InputImage image = InputImage.fromBitmap(bmp, 0);
        final TextRecognizer recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        final BarcodeScannerOptions bcOpts = new BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
                .build();
        final BarcodeScanner bcScanner = BarcodeScanning.getClient(bcOpts);

        // Chạy nhận diện mã QR/barcode trước rồi chạy OCR chữ
        bcScanner.process(image)
                .addOnCompleteListener(bcTask -> {
                    String foundBarcode = "";
                    if (bcTask.isSuccessful() && bcTask.getResult() != null) {
                        for (Barcode bc : bcTask.getResult()) {
                            String raw = bc.getRawValue();
                            if (raw != null && !raw.trim().isEmpty()) {
                                foundBarcode = raw.trim();
                                break;
                            }
                        }
                    }
                    final String bcFinal = foundBarcode;
                    recognizer.process(image)
                            .addOnSuccessListener(visionText -> {
                                try {
                                    JSONObject o = new JSONObject();
                                    o.put("ok", true);
                                    o.put("text", visionText.getText());
                                    o.put("barcode", bcFinal);
                                    o.put("preview", previewUrl);
                                    o.put("imgW", bmp.getWidth());
                                    o.put("imgH", bmp.getHeight());
                                    JSONArray lines = new JSONArray();
                                    for (Text.TextBlock block : visionText.getTextBlocks()) {
                                        for (Text.Line line : block.getLines()) {
                                            JSONObject lo = new JSONObject();
                                            lo.put("text", line.getText());
                                            Rect box = line.getBoundingBox();
                                            if (box != null) {
                                                lo.put("top", box.top);
                                                lo.put("left", box.left);
                                                lo.put("width", box.width());
                                                lo.put("height", box.height());
                                            }
                                            lines.put(lo);
                                        }
                                    }
                                    o.put("lines", lines);
                                    replyJson(id, o);
                                } catch (Exception e) {
                                    replyError(id, "Lỗi xử lý kết quả OCR: " + e.getMessage());
                                } finally {
                                    recognizer.close();
                                    bcScanner.close();
                                    bmp.recycle();
                                }
                            })
                            .addOnFailureListener(e -> {
                                recognizer.close();
                                bcScanner.close();
                                bmp.recycle();
                                replyError(id, "OCR thất bại: " + e.getMessage());
                            });
                });
    }

    private void startPrintA4(final int id, final String jobName, final String pagesJson) {
        try {
            JSONArray arr = new JSONArray(pagesJson);
            final List<byte[]> pages = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                String dataUrl = arr.getString(i);
                int comma = dataUrl.indexOf(',');
                String b64 = comma >= 0 ? dataUrl.substring(comma + 1) : dataUrl;
                pages.add(Base64.decode(b64, Base64.DEFAULT));
            }
            if (pages.isEmpty()) {
                replyError(id, "Không có trang A4 nào để in.");
                return;
            }
            PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
            if (pm == null) {
                replyError(id, "Thiết bị không hỗ trợ dịch vụ in.");
                return;
            }
            final String name = (jobName == null || jobName.trim().isEmpty()) ? "BangGia-A4" : jobName.trim();
            PrintAttributes attrs = new PrintAttributes.Builder()
                    .setMediaSize(PrintAttributes.MediaSize.ISO_A4.asLandscape())
                    .setColorMode(PrintAttributes.COLOR_MODE_MONOCHROME)
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .build();

            pm.print(name, new PrintDocumentAdapter() {
                private PrintedPdfDocument pdfDoc;
                private PrintAttributes printAttrs;

                @Override
                public void onLayout(PrintAttributes oldAttributes, PrintAttributes newAttributes,
                                     CancellationSignal cancellationSignal, LayoutResultCallback callback, Bundle extras) {
                    printAttrs = newAttributes;
                    pdfDoc = new PrintedPdfDocument(MainActivity.this, newAttributes);
                    if (cancellationSignal.isCanceled()) {
                        callback.onLayoutCancelled();
                        return;
                    }
                    PrintDocumentInfo info = new PrintDocumentInfo.Builder(name + ".pdf")
                            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                            .setPageCount(pages.size())
                            .build();
                    callback.onLayoutFinished(info, true);
                }

                @Override
                public void onWrite(PageRange[] pageRanges, ParcelFileDescriptor destination,
                                    CancellationSignal cancellationSignal, WriteResultCallback callback) {
                    try {
                        for (int i = 0; i < pages.size(); i++) {
                            if (cancellationSignal.isCanceled()) {
                                callback.onWriteCancelled();
                                if (pdfDoc != null) { pdfDoc.close(); pdfDoc = null; }
                                return;
                            }
                            if (!isPageInRanges(pageRanges, i)) continue;
                            PdfDocument.Page page = pdfDoc.startPage(i);
                            Canvas canvas = page.getCanvas();
                            canvas.drawColor(Color.WHITE);
                            byte[] raw = pages.get(i);
                            Bitmap bm = BitmapFactory.decodeByteArray(raw, 0, raw.length);
                            if (bm != null) {
                                int cw = canvas.getWidth();
                                int ch = canvas.getHeight();
                                float scale = Math.min(cw / (float) bm.getWidth(), ch / (float) bm.getHeight());
                                float dw = bm.getWidth() * scale;
                                float dh = bm.getHeight() * scale;
                                float left = (cw - dw) / 2f;
                                float top = (ch - dh) / 2f;
                                Rect dst = new Rect(Math.round(left), Math.round(top),
                                        Math.round(left + dw), Math.round(top + dh));
                                canvas.drawBitmap(bm, null, dst, null);
                                bm.recycle();
                            }
                            pdfDoc.finishPage(page);
                        }
                        try (FileOutputStream fos = new FileOutputStream(destination.getFileDescriptor())) {
                            pdfDoc.writeTo(fos);
                        }
                        callback.onWriteFinished(pageRanges);
                    } catch (Exception e) {
                        callback.onWriteFailed(e.getMessage());
                    } finally {
                        if (pdfDoc != null) {
                            pdfDoc.close();
                            pdfDoc = null;
                        }
                    }
                }

                private boolean isPageInRanges(PageRange[] ranges, int pageIndex) {
                    if (ranges == null || ranges.length == 0) return true;
                    for (PageRange r : ranges) {
                        if (pageIndex >= r.getStart() && pageIndex <= r.getEnd()) return true;
                    }
                    return false;
                }
            }, attrs);

            JSONObject o = new JSONObject();
            o.put("ok", true);
            o.put("pages", pages.size());
            replyJson(id, o);
        } catch (Exception e) {
            replyError(id, "Không mở được trình in A4: " + e.getMessage());
        }
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private static String formatVnd(long n) {
        String s = String.valueOf(n);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (s.length() - i) % 3 == 0) sb.append('.');
            sb.append(s.charAt(i));
        }
        return sb.toString() + "đ";
    }

    private static final String EXTRACT_PRODUCT_JS =
            "(function(){try{"
            + "var cleanName=function(t){return String(t||'').replace(/\\s+/g,' ').replace(/\\s*[-|–]\\s*B[áa]ch\\s*h[oó]a\\s*XANH.*$/i,'').trim();};"
            + "var unitMap=[['loc','Lốc'],['goi','Gói'],['chai','Chai'],['hop','Hộp'],['lon','Lon'],['tui','Túi'],['bich','Bịch'],['hu','Hũ'],['ly','Ly'],['to','Tô'],['cay','Cây'],['kg','Kg'],['vi','Vỉ'],['thung','Thùng']];"
            + "var fold=function(s){return String(s||'').normalize('NFD').replace(/[\\u0300-\\u036f]/g,'').replace(/đ/g,'d').replace(/Đ/g,'d').toLowerCase();};"
            + "var inferUnit=function(str){var f=fold(str);"
            + "for(var i=0;i<unitMap.length;i++){var k=unitMap[i][0];if(new RegExp('/\\\\s*(?:\\\\d+\\\\s*)?'+k+'\\\\b','i').test(f))return unitMap[i][1];}"
            + "for(var i=0;i<unitMap.length;i++){var k=unitMap[i][0];if(k!=='thung'&&new RegExp('\\\\b'+k+'\\\\b','i').test(f))return unitMap[i][1];}"
            + "return '';};"
            + "var parseNum=function(s){return parseInt(String(s||'').replace(/[^\\d]/g,''),10)||0;};"
            + "var stripParen=function(s){return String(s||'').replace(/\\([^)]*\\)/g,' ');};"
            + "var parsePriceFirst=function(s){var t=stripParen(s);var m=t.match(/(\\d{1,3}(?:\\.\\d{3})+)\\s*(?:đ|₫)/i);if(!m)return 0;var v=parseNum(m[1]);return(v>=1000&&v<=50000000)?v:0;};"
            + "var parsePriceUnit=function(s){var t=stripParen(s);var m=t.match(/(\\d{1,3}(?:\\.\\d{3})+)\\s*(?:đ|₫)(?:\\s*\\/\\s*([^\\n\\r()]{1,24}))?/i);if(!m)return{price:0,unit:''};var v=parseNum(m[1]);if(v<1000||v>50000000)return{price:0,unit:''};return{price:v,unit:m[2]?inferUnit('/'+m[2]):''};};"
            + "var isHiddenEl=function(el){return !!(el&&el.closest&&el.closest('[hidden]'));};"
            + "var isStrike=function(el){var cur=el;for(var d=0;cur&&d<4;d++,cur=cur.parentElement){var tn=(cur.tagName||'').toUpperCase();if(tn==='S'||tn==='DEL'||tn==='STRIKE')return true;if(cur.className&&String(cur.className).indexOf('line-through')>=0)return true;try{var cs=window.getComputedStyle(cur);if(cs&&cs.textDecorationLine&&cs.textDecorationLine.indexOf('line-through')>=0)return true;}catch(e){}}return false;};"
            + "var hasSamePriceChild=function(el,txt){var ch=el.children||[];for(var i=0;i<ch.length;i++){if(String(ch[i].textContent||'').replace(/\\s+/g,' ').trim()===txt)return true;}return false;};"
            + "var extractElemPrices=function(root){var norm=[],old=[],unit='';if(!root||!root.querySelectorAll)return{norm:norm,old:old,unit:unit};"
            + "var els=root.querySelectorAll('div,span,p,strong,b,s,del,li,a');"
            + "var re=/(\\d{1,3}(?:\\.\\d{3})+)\\s*(?:đ|₫)(?:\\s*\\/\\s*([^\\n\\r()]{1,24}))?/gi;"
            + "for(var i=0;i<els.length&&i<1500;i++){var el=els[i];var tn=(el.tagName||'').toUpperCase();if(tn==='SCRIPT'||tn==='STYLE'||tn==='NOSCRIPT'||tn==='SVG')continue;if(isHiddenEl(el))continue;"
            + "var tx=String(el.textContent||'').replace(/\\s+/g,' ').trim();if(!tx||tx.length>55)continue;if(tx.charAt(0)==='('&&tx.charAt(tx.length-1)===')')continue;if(hasSamePriceChild(el,tx))continue;"
            + "var m;re.lastIndex=0;while((m=re.exec(tx))!==null){var v=parseNum(m[1]);if(v<1000||v>50000000)continue;if(isStrike(el))old.push(v);else{norm.push(v);if(!unit&&m[2])unit=inferUnit('/'+m[2]);}}}"
            + "return{norm:norm,old:old,unit:unit};};"
            + "var sel='';try{sel=String(window.getSelection()||'').trim();}catch(e){}"
            + "if(sel){var sp=parsePriceUnit(sel);if(sp.price>=1000){var nm0=cleanName(sel.replace(/(\\d{1,3}(?:\\.\\d{3})+)\\s*(?:đ|₫)/i,''));return JSON.stringify([{name:nm0.toUpperCase(),price:sp.price,oprice:0,unit:sp.unit||inferUnit(sel),km:'',cprice:0,cqty:0,code:''}]);}}"
            + "var out=[],seen={};"
            + "var pushItem=function(name,price,oprice,unit,km,cprice,cqty,code){name=cleanName(name);if(!name||name.length<4||price<1000)return;var key=fold(name).slice(0,55)+'|'+price;if(seen[key])return;seen[key]=1;if(!oprice||oprice<=price)oprice=0;if(!unit)unit=inferUnit(name);out.push({name:name.toUpperCase(),price:price,oprice:oprice,unit:unit||'',km:cleanName(km||'').toUpperCase(),cprice:cprice||0,cqty:cqty||0,code:String(code||'').trim()});};"
            + "var mains=document.querySelectorAll('main');var visMain=null;for(var mi=0;mi<mains.length;mi++){var mn=mains[mi];if(!mn.hasAttribute('hidden')&&mn.offsetParent!==null){visMain=mn;break;}}if(!visMain){for(var mj=0;mj<mains.length;mj++){if(!mains[mj].hasAttribute('hidden')){visMain=mains[mj];break;}}}if(!visMain)visMain=document.body;"
            + "var h1=null;var h1s=visMain.querySelectorAll('h1');for(var hi=0;hi<h1s.length;hi++){if(!isHiddenEl(h1s[hi])){h1=h1s[hi];break;}}if(!h1)h1=document.querySelector('h1');"
            + "var h1t=h1?cleanName(h1.innerText||h1.textContent):'';"
            + "var isDetail=h1&&h1t.length>=5&&!/tim\\s*kiem|ket\\s*qua|bach\\s*hoa\\s*xanh$/i.test(fold(h1t));"
            + "if(isDetail){"
            + "var ldName='',ldLow=0,ldHigh=0,ldSku='';"
            + "var lds=document.querySelectorAll('script[type=\"application/ld+json\"]');"
            + "for(var li=0;li<lds.length;li++){try{var jd=JSON.parse(lds[li].textContent||'{}');if(jd&&jd['@type']==='Product'){ldName=jd.name||'';ldSku=String(jd.sku||jd.gtin13||jd.gtin||'');var of=jd.offers;if(of){var lo=parseFloat(of.lowPrice||of.price||0)||0;var hi=parseFloat(of.highPrice||of.price||0)||0;if(lo>=1000)ldLow=Math.round(lo);if(hi>=1000)ldHigh=Math.round(hi);}}}catch(e){}}"
            + "var dPrice=0,dOld=0,dUnit='',dCprice=0,dCqty=0,dKm='',dCode='';"
            + "var slides=visMain.querySelectorAll('.swiper-list-cate-search .swiper-slide');"
            + "var tiles=[];"
            + "for(var si=0;si<slides.length;si++){var sl=slides[si];if(isHiddenEl(sl))continue;var img=sl.querySelector('img');var alt=img?(img.getAttribute('alt')||''):'';"
            + "var isSel=!!(sl.querySelector('.icon__radio_selected')||sl.querySelector('[class*=\"radio_selected\"]'));"
            + "var stEl=sl.querySelector('.line-through,s,del');var sOld=stEl?parsePriceFirst(stEl.textContent):0;"
            + "var boldEl=sl.querySelector('.font-bold');var sCur=boldEl?parsePriceFirst(boldEl.textContent):0;"
            + "if(!sCur){var ep=extractElemPrices(sl);if(ep.norm.length)sCur=ep.norm[0];if(!sOld&&ep.old.length)sOld=ep.old[0];}"
            + "if(sCur>=1000)tiles.push({alt:alt,isSel:isSel,curP:sCur,oldP:sOld,isThung:/\\bthung\\b/.test(fold(alt))});}"
            + "if(tiles.length){var chosen=tiles.find(function(t){return t.isSel;})||tiles[0];dPrice=chosen.curP;dOld=chosen.oldP>dPrice?chosen.oldP:0;dUnit=chosen.isThung?'Thùng':(inferUnit('/'+chosen.alt)||inferUnit(chosen.alt)||inferUnit(h1t));"
            + "if(!chosen.isThung){var thTile=tiles.find(function(t){return t.isThung;});if(thTile){dCprice=thTile.curP;var qm=fold(thTile.alt).match(/\\bthung(?:\\s+[a-z])?\\s+(\\d{1,3})\\b/);if(qm)dCqty=parseInt(qm[1],10)||0;}}}"
            + "var buyRoot=h1.parentElement;"
            + "for(var bi=0;bi<5&&buyRoot&&buyRoot.tagName!=='BODY'&&buyRoot.tagName!=='MAIN';bi++){var bt=buyRoot.textContent||'';if(/\\d{1,3}\\.\\d{3}\\s*(?:đ|₫)/.test(bt)&&!buyRoot.querySelector('.box_product'))break;buyRoot=buyRoot.parentElement;}"
            + "if(!buyRoot||buyRoot.tagName==='BODY')buyRoot=visMain;"
            + "if(!dPrice){var pr=extractElemPrices(buyRoot);if(pr.norm.length){dPrice=pr.norm[0];dOld=pr.old.filter(function(x){return x>dPrice;})[0]||0;dUnit=pr.unit||inferUnit(h1t);}}"
            + "if(!dPrice&&ldLow){dPrice=ldLow;dOld=ldHigh>ldLow?ldHigh:0;dUnit=inferUnit(ldName||h1t);}"
            + "var promoBox=null;var fires=visMain.querySelectorAll('i.icon-fire');"
            + "for(var fi=0;fi<fires.length;fi++){var pNode=fires[fi].parentElement;if(pNode&&pNode.parentElement){var cand=pNode.parentElement;var cf=fold(cand.textContent||'');if(cf.indexOf('mua kem')<0&&!cand.querySelector('.box_product')){promoBox=cand;break;}}}"
            + "if(!promoBox){var hdrs=visMain.querySelectorAll('div,h2,h3,h4,p,span');for(var pi=0;pi<hdrs.length;pi++){var he=hdrs[pi];if(isHiddenEl(he))continue;var ht=cleanName(he.textContent);if(ht.length<8||ht.length>32)continue;var hf=fold(ht);if((/uu\\s*dai\\s*dac\\s*biet/.test(hf)||/^khuyen\\s*mai$/.test(hf))&&he.parentElement&&!he.parentElement.querySelector('.box_product')){promoBox=he.parentElement;break;}}}"
            + "if(promoBox){var pLines=[],pSeen={};var pls=promoBox.querySelectorAll('span,li,p,div');for(var qi=0;qi<pls.length&&pLines.length<2;qi++){var pe=pls[qi];if(isHiddenEl(pe))continue;var pt=cleanName(pe.textContent);if(pt.length<6||pt.length>140)continue;if(hasSamePriceChild(pe,pt))continue;var pf=fold(pt);if(/uu\\s*dai\\s*dac\\s*biet|mua\\s*kem|^khuyen\\s*mai$|^mua$|^xem\\s*them$|^dong$/.test(pf))continue;if(pSeen[pf])continue;pSeen[pf]=1;pLines.push(pt);}if(pLines.length)dKm=pLines.join(' ');}"
            + "if(!dKm&&buyRoot&&!buyRoot.querySelector('.box_product')){var oel=buyRoot.querySelector('[class*=\"FF7B01\"],[class*=\"ff7b01\"]');if(oel){var ot=cleanName(oel.textContent);if(ot.length>=6&&ot.length<=120)dKm=ot;}}"
            + "if(/^\\d{8,14}$/.test(ldSku))dCode=ldSku;"
            + "else if(buyRoot){var pcEl=buyRoot.getAttribute&&buyRoot.getAttribute('product-code')?buyRoot:null;if(!pcEl){var pcs=buyRoot.querySelectorAll('[product-code]');for(var ci=0;ci<pcs.length;ci++){if(!pcs[ci].closest('.box_product')){pcEl=pcs[ci];break;}}}if(pcEl)dCode=pcEl.getAttribute('product-code')||'';}"
            + "if(dPrice>=1000)pushItem(h1t||ldName,dPrice,dOld,dUnit,dKm,dCprice,dCqty,dCode);"
            + "}"
            + "var cards=visMain.querySelectorAll('.box_product');"
            + "for(var i=0;i<cards.length&&out.length<15;i++){var c=cards[i];if(isHiddenEl(c))continue;var vi=null;try{var rawVi=c.getAttribute('data-view-item');if(rawVi)vi=JSON.parse(rawVi);}catch(e){}"
            + "var cCode=c.getAttribute('product-code')||'';if(!cCode){var ce=c.querySelector('[product-code]');if(ce)cCode=ce.getAttribute('product-code')||'';}"
            + "var nEl=c.querySelector('h3.product_name,h3,a[title]');var cName=(nEl?(nEl.textContent||nEl.getAttribute('title')||''):'')||(vi&&vi.item_name?vi.item_name:'');"
            + "var pEl=c.querySelector('.product_price');var pu=pEl?parsePriceUnit(pEl.textContent):{price:0,unit:''};var cPrice=pu.price||(vi&&vi.price?parseInt(vi.price,10)||0:0);"
            + "var cSt=c.querySelector('.line-through,s,del');var cOld=cSt?parsePriceFirst(cSt.textContent):0;"
            + "var cKmEl=c.querySelector('[class*=\"FF7B01\"],[class*=\"ff7b01\"]');var cKm=cKmEl?cleanName(cKmEl.textContent):'';"
            + "if(cPrice>=1000)pushItem(cName,cPrice,cOld,pu.unit||inferUnit(cName),cKm,0,0,cCode);}"
            + "if(!out.length){var gCards=document.querySelectorAll('div.g,div.MjjYud,article,a[href]');"
            + "for(var gi=0;gi<gCards.length&&out.length<15;gi++){var gc=gCards[gi];if(isHiddenEl(gc))continue;var gt=(gc.innerText||gc.textContent||'').trim();if(gt.length<10||gt.length>600)continue;if(!/\\d{1,3}(?:\\.\\d{3})+\\s*(?:đ|₫)/.test(gt))continue;"
            + "if(location.hostname.indexOf('google.')>=0&&gt.toLowerCase().indexOf('bachhoaxanh')<0&&(gc.innerHTML||'').indexOf('bachhoaxanh')<0)continue;"
            + "var tEl=gc.querySelector('h3,h2,h4,[class*=\"name\"],[class*=\"title\"]');var rNm=tEl?(tEl.textContent||''):(gc.getAttribute('title')||'');"
            + "if(!rNm){var ls=gt.split('\\n').map(function(z){return z.trim();}).filter(function(z){return z.length>=6&&!/^[\\d.,\\sđ₫/%-]+$/i.test(z)&&!/mua ngay|them vao|xem them|giam gia/i.test(fold(z));});rNm=ls[0]||'';}"
            + "var gp=extractElemPrices(gc);if(!gp.norm.length)continue;var gp0=gp.norm[0];var go0=gp.old.filter(function(x){return x>gp0;})[0]||0;pushItem(rNm,gp0,go0,gp.unit,'',0,0,'');}}"
            + "return JSON.stringify(out.slice(0,15));"
            + "}catch(e){return JSON.stringify([]);}})();";

    private void showProductLookupDialog(final int id, final String initialQuery) {
        final String initQ = initialQuery == null ? "" : initialQuery.trim();
        final boolean isBarcode = initQ.matches("^\\d{8,14}$");
        final boolean[] replied = {false};
        final boolean[] useGoogle = {isBarcode};

        final Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Light_NoActionBar);
        Window dw = dialog.getWindow();
        if (dw != null) {
            dw.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            if (Build.VERSION.SDK_INT >= 21) {
                dw.setStatusBarColor(Color.parseColor("#0A8048"));
            }
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        // Top toolbar (#0A8048)
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.VERTICAL);
        topBar.setBackgroundColor(Color.parseColor("#0A8048"));
        topBar.setPadding(dp(8), dp(8), dp(8), dp(8));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);

        Button closeBtn = new Button(this);
        closeBtn.setText("✕");
        closeBtn.setTextColor(Color.WHITE);
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        closeBtn.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        closeBtn.setLayoutParams(closeLp);
        closeBtn.setPadding(0, 0, 0, 0);
        row1.addView(closeBtn);

        final EditText searchInput = new EditText(this);
        searchInput.setText(initQ);
        searchInput.setHint("Tên SP hoặc mã vạch…");
        searchInput.setSingleLine(true);
        searchInput.setTextColor(Color.parseColor("#18202A"));
        searchInput.setHintTextColor(Color.parseColor("#6B7480"));
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        searchInput.setPadding(dp(10), dp(6), dp(10), dp(6));
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.WHITE);
        inputBg.setCornerRadius(dp(8));
        searchInput.setBackground(inputBg);
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        inputLp.setMargins(dp(4), 0, dp(6), 0);
        searchInput.setLayoutParams(inputLp);
        row1.addView(searchInput);

        Button goBtn = new Button(this);
        goBtn.setText("Tìm");
        goBtn.setAllCaps(false);
        goBtn.setTextColor(Color.parseColor("#0A8048"));
        goBtn.setTypeface(null, Typeface.BOLD);
        goBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        GradientDrawable goBg = new GradientDrawable();
        goBg.setColor(Color.WHITE);
        goBg.setCornerRadius(dp(8));
        goBtn.setBackground(goBg);
        goBtn.setPadding(dp(12), 0, dp(12), 0);
        goBtn.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        row1.addView(goBtn);

        topBar.addView(row1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Mode switch row: Bách Hóa Xanh | Google BHX
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setPadding(dp(4), dp(6), dp(4), 0);

        final Button bhxTab = new Button(this);
        bhxTab.setText("Bách Hóa Xanh");
        bhxTab.setAllCaps(false);
        bhxTab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        bhxTab.setPadding(dp(8), 0, dp(8), 0);
        LinearLayout.LayoutParams tabLp1 = new LinearLayout.LayoutParams(0, dp(34), 1f);
        tabLp1.setMargins(0, 0, dp(4), 0);
        bhxTab.setLayoutParams(tabLp1);

        final Button ggTab = new Button(this);
        ggTab.setText("Google BHX (mã vạch)");
        ggTab.setAllCaps(false);
        ggTab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        ggTab.setPadding(dp(8), 0, dp(8), 0);
        LinearLayout.LayoutParams tabLp2 = new LinearLayout.LayoutParams(0, dp(34), 1f);
        tabLp2.setMargins(dp(4), 0, 0, 0);
        ggTab.setLayoutParams(tabLp2);

        row2.addView(bhxTab);
        row2.addView(ggTab);
        topBar.addView(row2, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Center WebView + ProgressBar
        FrameLayout webWrap = new FrameLayout(this);
        final WebView lookupWeb = new WebView(this);
        WebSettings ws = lookupWeb.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        if (Build.VERSION.SDK_INT >= 21) {
            ws.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }
        String ua = ws.getUserAgentString();
        if (ua != null) ws.setUserAgentString(ua.replace("; wv", ""));
        try {
            CookieManager.getInstance().setAcceptCookie(true);
            if (Build.VERSION.SDK_INT >= 21) {
                CookieManager.getInstance().setAcceptThirdPartyCookies(lookupWeb, true);
            }
        } catch (Exception ignored) { }
        webWrap.addView(lookupWeb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setIndeterminate(true);
        pb.setVisibility(View.GONE);
        webWrap.addView(pb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(4), Gravity.TOP));

        root.addView(webWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom bar
        LinearLayout botBar = new LinearLayout(this);
        botBar.setOrientation(LinearLayout.VERTICAL);
        botBar.setBackgroundColor(Color.parseColor("#F3F5F4"));
        botBar.setPadding(dp(12), dp(8), dp(12), dp(10));

        TextView tip = new TextView(this);
        tip.setText("Mở đúng sản phẩm trên trang (hoặc ngay trang kết quả), rồi bấm nút bên dưới:");
        tip.setTextColor(Color.parseColor("#4A535E"));
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tip.setPadding(0, 0, 0, dp(6));
        botBar.addView(tip);

        Button pickBtn = new Button(this);
        pickBtn.setText("✓ Lấy Tên & Giá trên trang này");
        pickBtn.setAllCaps(false);
        pickBtn.setTextColor(Color.WHITE);
        pickBtn.setTypeface(null, Typeface.BOLD);
        pickBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        GradientDrawable pickBg = new GradientDrawable();
        pickBg.setColor(Color.parseColor("#0A8048"));
        pickBg.setCornerRadius(dp(10));
        pickBtn.setBackground(pickBg);
        botBar.addView(pickBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        root.addView(botBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dialog.setContentView(root);

        final Runnable styleTabs = () -> {
            GradientDrawable onBg = new GradientDrawable();
            onBg.setColor(Color.WHITE);
            onBg.setCornerRadius(dp(8));
            GradientDrawable offBg = new GradientDrawable();
            offBg.setColor(Color.parseColor("#086A3B"));
            offBg.setCornerRadius(dp(8));
            if (useGoogle[0]) {
                ggTab.setBackground(onBg);
                ggTab.setTextColor(Color.parseColor("#0A8048"));
                ggTab.setTypeface(null, Typeface.BOLD);
                bhxTab.setBackground(offBg);
                bhxTab.setTextColor(Color.WHITE);
                bhxTab.setTypeface(null, Typeface.NORMAL);
            } else {
                bhxTab.setBackground(onBg);
                bhxTab.setTextColor(Color.parseColor("#0A8048"));
                bhxTab.setTypeface(null, Typeface.BOLD);
                ggTab.setBackground(offBg);
                ggTab.setTextColor(Color.WHITE);
                ggTab.setTypeface(null, Typeface.NORMAL);
            }
        };

        final Runnable runSearch = () -> {
            String q = searchInput.getText().toString().trim();
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
            if (q.isEmpty()) {
                lookupWeb.loadUrl("https://www.bachhoaxanh.com/");
                return;
            }
            if (useGoogle[0]) {
                lookupWeb.loadUrl("https://www.google.com/search?q=" + Uri.encode("site:bachhoaxanh.com " + q));
            } else {
                lookupWeb.loadUrl("https://www.bachhoaxanh.com/tim-kiem?key=" + Uri.encode(q));
            }
        };

        lookupWeb.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url == null) return true;
                String low = url.toLowerCase();
                return !(low.startsWith("http://") || low.startsWith("https://"));
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (Build.VERSION.SDK_INT >= 21 && request != null && request.getUrl() != null) {
                    String s = request.getUrl().getScheme();
                    return s == null || !(s.equalsIgnoreCase("http") || s.equalsIgnoreCase("https"));
                }
                return false;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                pb.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pb.setVisibility(View.GONE);
            }
        });

        lookupWeb.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                pb.setVisibility(newProgress < 100 ? View.VISIBLE : View.GONE);
            }
        });

        closeBtn.setOnClickListener(v -> dialog.dismiss());
        goBtn.setOnClickListener(v -> runSearch.run());
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                runSearch.run();
                return true;
            }
            return false;
        });
        bhxTab.setOnClickListener(v -> {
            useGoogle[0] = false;
            styleTabs.run();
            runSearch.run();
        });
        ggTab.setOnClickListener(v -> {
            useGoogle[0] = true;
            styleTabs.run();
            runSearch.run();
        });

        pickBtn.setOnClickListener(v -> lookupWeb.evaluateJavascript(EXTRACT_PRODUCT_JS, result -> {
            try {
                if (result == null || "null".equals(result)) {
                    Toast.makeText(MainActivity.this,
                            "Chưa thấy giá trên trang này. Anh bấm vào sản phẩm để mở chi tiết rồi bấm lại nhé.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                String unquoted = new JSONObject("{\"r\":" + result + "}").getString("r");
                final JSONArray arr = new JSONArray(unquoted);
                if (arr.length() == 0) {
                    Toast.makeText(MainActivity.this,
                            "Chưa thấy giá trên trang này. Anh bấm vào sản phẩm để mở chi tiết rồi bấm lại nhé.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                if (arr.length() == 1) {
                    JSONObject item = arr.getJSONObject(0);
                    JSONObject resp = new JSONObject();
                    resp.put("ok", true);
                    resp.put("item", item);
                    replied[0] = true;
                    replyJson(id, resp);
                    dialog.dismiss();
                    return;
                }
                String[] labels = new String[arr.length()];
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject it = arr.getJSONObject(i);
                    long p = it.optLong("price", 0);
                    long op = it.optLong("oprice", 0);
                    long cp = it.optLong("cprice", 0);
                    String km = it.optString("km", "").trim();
                    String nm = it.optString("name", "");
                    if (nm.length() > 60) nm = nm.substring(0, 60) + "…";
                    if (km.length() > 50) km = km.substring(0, 50) + "…";
                    labels[i] = nm + "\n" + formatVnd(p) + (op > p ? " (gốc " + formatVnd(op) + ")" : "") + (cp > 0 ? " · Thùng " + formatVnd(cp) : "") + (!km.isEmpty() ? "\nKM: " + km : "");
                }
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Chọn sản phẩm để lấy giá")
                        .setItems(labels, (d, which) -> {
                            try {
                                JSONObject resp = new JSONObject();
                                resp.put("ok", true);
                                resp.put("item", arr.getJSONObject(which));
                                replied[0] = true;
                                replyJson(id, resp);
                                dialog.dismiss();
                            } catch (Exception e) {
                                Toast.makeText(MainActivity.this, "Lỗi chọn sản phẩm: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                            }
                        })
                        .setNegativeButton("Đóng", null)
                        .show();
            } catch (Exception e) {
                Toast.makeText(MainActivity.this,
                        "Không đọc được giá trên trang: " + e.getMessage(),
                        Toast.LENGTH_SHORT).show();
            }
        }));

        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                if (lookupWeb.canGoBack()) lookupWeb.goBack();
                else dialog.dismiss();
                return true;
            }
            return false;
        });

        dialog.setOnDismissListener(d -> {
            if (!replied[0]) {
                replied[0] = true;
                replyError(id, "cancel");
            }
            try {
                lookupWeb.stopLoading();
                lookupWeb.loadUrl("about:blank");
                lookupWeb.destroy();
            } catch (Exception ignored) { }
        });

        styleTabs.run();
        dialog.show();
        runSearch.run();
    }

    private static String errText(Exception e) {
        if (e instanceof SocketTimeoutException) return "hết thời gian chờ (máy in không phản hồi)";
        if (e instanceof NoRouteToHostException) return "không tìm thấy máy in trong mạng (điện thoại chưa vào wifi siêu thị?)";
        if (e instanceof UnknownHostException) return "địa chỉ IP không đúng";
        if (e instanceof ConnectException) return "không kết nối được máy in (máy tắt, khác mạng wifi, hoặc cổng 9100 đang bận)";
        return String.valueOf(e.getMessage());
    }

    private class Bridge {
        @JavascriptInterface
        public void scan(final int id) {
            runOnUiThread(() -> startScan(id));
        }

        @JavascriptInterface
        public void ocrCamera(final int id) {
            runOnUiThread(() -> startOcrCamera(id));
        }

        @JavascriptInterface
        public void ocrGallery(final int id) {
            runOnUiThread(() -> startOcrGallery(id));
        }

        @JavascriptInterface
        public void consumePendingOcr() {
            runOnUiThread(() -> flushPendingOcr());
        }

        @JavascriptInterface
        public void lookupProduct(final int id, final String query) {
            runOnUiThread(() -> showProductLookupDialog(id, query));
        }

        @JavascriptInterface
        public void ocrBase64(final int id, final String dataUrl) {
            new Thread(() -> {
                try {
                    int comma = dataUrl.indexOf(',');
                    String b64 = comma >= 0 ? dataUrl.substring(comma + 1) : dataUrl;
                    processOcrBytes(id, Base64.decode(b64, Base64.DEFAULT));
                } catch (Exception e) {
                    replyError(id, "Không đọc được ảnh: " + e.getMessage());
                }
            }).start();
        }

        @JavascriptInterface
        public void printA4(final int id, final String jobName, final String pagesJson) {
            runOnUiThread(() -> startPrintA4(id, jobName, pagesJson));
        }

        @JavascriptInterface
        public void ping(final int id, final String ip, final int port) {
            new Thread(() -> {
                try (Socket so = new Socket()) {
                    so.connect(new InetSocketAddress(ip, port), 4000);
                    reply(id, true, null, -1);
                } catch (Exception e) {
                    reply(id, false, errText(e), -1);
                }
            }).start();
        }

        @JavascriptInterface
        public void send(final int id, final String ip, final int port, final String b64) {
            new Thread(() -> {
                try (Socket so = new Socket()) {
                    byte[] data = Base64.decode(b64, Base64.DEFAULT);
                    so.connect(new InetSocketAddress(ip, port), 5000);
                    so.setSoTimeout(15000);
                    OutputStream out = so.getOutputStream();
                    out.write(data);
                    out.flush();
                    try { Thread.sleep(300); } catch (InterruptedException ignored) { }
                    reply(id, true, null, data.length);
                } catch (Exception e) {
                    reply(id, false, errText(e), -1);
                }
            }).start();
        }
    }
}
