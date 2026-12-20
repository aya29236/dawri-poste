package tn.dawri.poste.data.remote;

import androidx.annotation.Nullable;

import com.google.gson.JsonObject;

import tn.dawri.poste.core.AppResult;

public interface QueueApiSource {
    AppResult<JsonObject> post(String path, JsonObject body, @Nullable String idempotencyKey);

    AppResult<JsonObject> get(String path);
}
