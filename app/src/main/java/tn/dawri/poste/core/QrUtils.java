package tn.dawri.poste.core;

import android.graphics.Bitmap;
import android.graphics.Color;

import androidx.annotation.Nullable;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

/**
 * ZXing QR bitmap generator and DAWRI:v<N>:<branchId>:<token> parser.
 */
public final class QrUtils {
    private QrUtils() {}

    @Nullable
    public static Bitmap generateQrBitmap(String content, int sizePx) {
        if (content == null || content.isEmpty() || sizePx <= 0) {
            return null;
        }
        try {
            QRCodeWriter writer = new QRCodeWriter();
            BitMatrix matrix = writer.encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx);
            Bitmap bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            for (int x = 0; x < sizePx; x++) {
                for (int y = 0; y < sizePx; y++) {
                    bitmap.setPixel(x, y, matrix.get(x, y) ? Color.parseColor("#16183D") : Color.WHITE);
                }
            }
            return bitmap;
        } catch (WriterException ignored) {
            return null;
        }
    }

    public static final class ParsedBranchQr {
        public final int version;
        public final String branchId;
        public final String token;

        public ParsedBranchQr(int version, String branchId, String token) {
            this.version = version;
            this.branchId = branchId;
            this.token = token;
        }
    }

    @Nullable
    public static ParsedBranchQr parseBranchQr(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        String[] parts = trimmed.split(":");
        if (parts.length != 4 || !"DAWRI".equals(parts[0]) || !parts[1].startsWith("v")) {
            return null;
        }
        try {
            int version = Integer.parseInt(parts[1].substring(1));
            if (version <= 0 || parts[2].isEmpty() || parts[3].isEmpty()) {
                return null;
            }
            return new ParsedBranchQr(version, parts[2], parts[3]);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
