package tn.dawri.poste.core;

import androidx.annotation.Nullable;

public final class AppResult<T> {
    @Nullable
    public final T data;
    @Nullable
    public final String errorCode;
    @Nullable
    public final String errorMessage;

    private AppResult(@Nullable T data, @Nullable String errorCode, @Nullable String errorMessage) {
        this.data = data;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
    }

    public boolean isSuccess() {
        return errorCode == null;
    }

    public static <T> AppResult<T> success(T data) {
        return new AppResult<>(data, null, null);
    }

    public static <T> AppResult<T> error(String code, String message) {
        return new AppResult<>(null, code, message);
    }
}
