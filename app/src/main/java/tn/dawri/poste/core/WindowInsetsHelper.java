package tn.dawri.poste.core;

import android.view.View;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public final class WindowInsetsHelper {
    private WindowInsetsHelper() {}

    public static void applyTopInsetPadding(View target) {
        final int initialTop = target.getPaddingTop();
        ViewCompat.setOnApplyWindowInsetsListener(target, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), initialTop + bars.top, v.getPaddingRight(), v.getPaddingBottom());
            return insets;
        });
    }

    public static void applyBottomInsetPadding(View target) {
        final int initialBottom = target.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(target, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), initialBottom + bars.bottom);
            return insets;
        });
    }
}
