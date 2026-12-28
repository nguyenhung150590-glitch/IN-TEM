package vn.temgia.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Rect;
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
import android.util.Base64;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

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

    private int pendingOcrId = -1;
    private File ocrPhotoFile = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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
        web.setWebViewClient(new WebViewClient());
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
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_CAM_PERM) {
            int id = pendingOcrId;
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (id > 0) launchOcrCamera(id);
            } else {
                pendingOcrId = -1;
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
            pendingOcrId = -1;
            if (id <= 0) return;
            if (resultCode != RESULT_OK || ocrPhotoFile == null || !ocrPhotoFile.exists()) {
                replyError(id, "cancel");
                return;
            }
            final File f = ocrPhotoFile;
            new Thread(() -> processOcrFile(id, f)).start();
            return;
        }
        if (requestCode == REQ_OCR_GAL) {
            final int id = pendingOcrId;
            pendingOcrId = -1;
            if (id <= 0) return;
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                replyError(id, "cancel");
                return;
            }
            final Uri uri = data.getData();
            new Thread(() -> processOcrUri(id, uri)).start();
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
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", ocrPhotoFile);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_OCR_CAM);
        } catch (Exception e) {
            pendingOcrId = -1;
            replyError(id, "Không mở được camera: " + e.getMessage());
        }
    }

    private void startOcrGallery(final int id) {
        try {
            pendingOcrId = id;
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            startActivityForResult(Intent.createChooser(i, "Chọn ảnh tem giá"), REQ_OCR_GAL);
        } catch (Exception e) {
            pendingOcrId = -1;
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
