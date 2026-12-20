package tn.dawri.poste.core;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * Resizes picked avatars to max 128x128 JPEG Base64 (<= 25,000 chars) so no Firebase Storage is needed.
 */
public final class ImageUtils {
    public static final int MAX_DIM_PX = 128;
    public static final int MAX_BASE64_CHARS = 24_500; // safely under 25,000 Firestore rules cap

    private ImageUtils() {}

    @Nullable
    public static String uriToThumbnailBase64(ContentResolver resolver, Uri uri) {
        if (resolver == null || uri == null) {
            return null;
        }
        try (InputStream in = resolver.openInputStream(uri)) {
            if (in == null) {
                return null;
            }
            Bitmap source = BitmapFactory.decodeStream(in);
            if (source == null) {
                return null;
            }
            Bitmap scaled = scaleDown(source, MAX_DIM_PX);
            int quality = 82;
            String encoded = null;
            while (quality >= 25) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out);
                encoded = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
                if (encoded.length() <= MAX_BASE64_CHARS) {
                    break;
                }
                quality -= 12;
            }
            if (scaled != source) {
                scaled.recycle();
            }
            source.recycle();
            return (encoded != null && encoded.length() <= MAX_BASE64_CHARS) ? encoded : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    @Nullable
    public static Bitmap base64ToBitmap(@Nullable String base64) {
        if (base64 == null || base64.trim().isEmpty()) {
            return null;
        }
        try {
            byte[] bytes = Base64.decode(base64, Base64.NO_WRAP);
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static Bitmap scaleDown(Bitmap src, int maxDim) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= maxDim && h <= maxDim) {
            return src;
        }
        float ratio = Math.min((float) maxDim / w, (float) maxDim / h);
        int nw = Math.max(1, Math.round(w * ratio));
        int nh = Math.max(1, Math.round(h * ratio));
        return Bitmap.createScaledBitmap(src, nw, nh, true);
    }
}
