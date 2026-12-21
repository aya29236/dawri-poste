package tn.dawri.poste.data.remote;

import android.util.Log;

import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import tn.dawri.poste.BuildConfig;
import tn.dawri.poste.core.AppResult;

/**
 * HTTPS-only OkHttp client for Vercel Serverless Functions.
 * Attaches Firebase ID token + X-Firebase-AppCheck + Idempotency-Key
 * and performs exactly one automatic token-refresh retry on HTTP 401.
 */
public class VercelApiClient implements QueueApiSource {
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final long APP_CHECK_FORCE_REFRESH_COOLDOWN_MS = 60_000L;

    private final OkHttpClient client;
    private final AuthSource authSource;
    private final Gson gson;
    private final String baseUrl;
    private volatile long lastAppCheckForceRefreshMs = 0L;

    public VercelApiClient(AuthSource authSource, Gson gson) {
        this.authSource = authSource;
        this.gson = gson;
        String configured = BuildConfig.VERCEL_API_BASE_URL;
        this.baseUrl = configured.endsWith("/") ? configured.substring(0, configured.length() - 1) : configured;
        this.client = new OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();
    }

    @Override
    public AppResult<JsonObject> post(String path, JsonObject body, @Nullable String idempotencyKey) {
        String key = (idempotencyKey == null || idempotencyKey.trim().isEmpty())
                ? UUID.randomUUID().toString()
                : idempotencyKey.trim();
        return executeWithRetry("POST", path, body, key, false, false);
    }

    @Override
    public AppResult<JsonObject> get(String path) {
        return executeWithRetry("GET", path, null, null, false, false);
    }

    private AppResult<JsonObject> executeWithRetry(String method, String path, @Nullable JsonObject body,
                                                   @Nullable String idempotencyKey,
                                                   boolean refreshAuth, boolean refreshAppCheck) {
        if (!baseUrl.startsWith("https://")) {
            return AppResult.error("INSECURE_URL", "VERCEL_API_BASE_URL must use HTTPS.");
        }

        AppResult<String> idTokenRes = awaitToken(false, refreshAuth);
        if (!idTokenRes.isSuccess() || idTokenRes.data == null) {
            return AppResult.error(idTokenRes.errorCode, idTokenRes.errorMessage);
        }
        AppResult<String> appCheckRes = awaitToken(true, refreshAppCheck);
        if (!appCheckRes.isSuccess() || appCheckRes.data == null) {
            Log.w("VercelApiClient", "AppCheck token error: " + appCheckRes.errorMessage);
            return AppResult.error(appCheckRes.errorCode, appCheckRes.errorMessage);
        }

        String url = baseUrl + (path.startsWith("/") ? path : "/" + path);
        Request.Builder rb = new Request.Builder()
                .url(url)
                .header("Authorization", "Bearer " + idTokenRes.data)
                .header("X-Firebase-AppCheck", appCheckRes.data)
                .header("Accept", "application/json");

        if (idempotencyKey != null) {
            rb.header("Idempotency-Key", idempotencyKey);
        }
        if ("POST".equals(method)) {
            rb.post(RequestBody.create(gson.toJson(body == null ? new JsonObject() : body), JSON));
        } else {
            rb.get();
        }

        try (Response response = client.newCall(rb.build()).execute()) {
            String raw = response.body() != null ? response.body().string() : "";
            if (response.code() == 401 && !refreshAuth && !refreshAppCheck) {
                AppResult<JsonObject> err = parseError(raw, 401);
                if ("INVALID_AUTH_TOKEN".equals(err.errorCode)) {
                    return executeWithRetry(method, path, body, idempotencyKey, true, false);
                }
                if ("INVALID_APP_CHECK".equals(err.errorCode)) {
                    long now = System.currentTimeMillis();
                    if (now - lastAppCheckForceRefreshMs >= APP_CHECK_FORCE_REFRESH_COOLDOWN_MS) {
                        lastAppCheckForceRefreshMs = now;
                        return executeWithRetry(method, path, body, idempotencyKey, false, true);
                    }
                    return AppResult.error(
                            "INVALID_APP_CHECK",
                            "App Check rejected this device. Register its DebugAppCheckProvider UUID in Firebase Console."
                    );
                }
                return err;
            }
            if (!response.isSuccessful()) {
                return parseError(raw, response.code());
            }
            JsonObject parsed = raw.isEmpty() ? new JsonObject() : JsonParser.parseString(raw).getAsJsonObject();
            return AppResult.success(parsed);
        } catch (IOException | RuntimeException e) {
            return AppResult.error("NETWORK_ERROR", e.getMessage() != null ? e.getMessage() : "Connection failed.");
        }
    }

    private AppResult<JsonObject> parseError(String raw, int statusCode) {
        try {
            JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
            String code = obj.has("error") ? obj.get("error").getAsString() : ("HTTP_" + statusCode);
            String msg = obj.has("message") ? obj.get("message").getAsString() : "Request failed.";
            return AppResult.error(code, msg);
        } catch (RuntimeException ignored) {
            return AppResult.error("HTTP_" + statusCode, "Server returned status " + statusCode);
        }
    }

    private AppResult<String> awaitToken(boolean appCheck, boolean forceRefresh) {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<AppResult<String>> ref = new AtomicReference<>();
        AuthSource.Callback<String> cb = res -> {
            ref.set(res);
            latch.countDown();
        };
        if (appCheck) {
            authSource.getAppCheckToken(forceRefresh, cb);
        } else {
            authSource.getIdToken(forceRefresh, cb);
        }
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                return AppResult.error("TOKEN_TIMEOUT", "Timed out obtaining security token.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return AppResult.error("INTERRUPTED", "Token request interrupted.");
        }
        return ref.get() != null ? ref.get() : AppResult.error("TOKEN_ERROR", "Missing token response.");
    }
}
