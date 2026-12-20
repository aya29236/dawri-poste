package tn.dawri.poste.data.remote;

import android.net.Uri;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import tn.dawri.poste.core.AppResult;

/**
 * Queries Vercel GET /api/postal/lookup?q=... on explicit admin Lookup button click.
 * Uses local bundled Tunisian postal dataset first (approximate centroids; verify pin before saving).
 */
public class VercelPostalLookupSource implements PostalLookupSource {
    private final QueueApiSource api;

    private static final List<PostalMatch> LOCAL_FALLBACK = Arrays.asList(
            new PostalMatch("1000", "Tunis", "Tunis RP / Centre-Ville", 36.8002, 10.1815, "local_dataset"),
            new PostalMatch("1002", "Tunis", "Tunis Belvedere", 36.8190, 10.1780, "local_dataset"),
            new PostalMatch("1004", "Tunis", "El Menzah 1", 36.8358, 10.1684, "local_dataset"),
            new PostalMatch("1082", "Tunis", "Cite Mahrajene", 36.8286, 10.1840, "local_dataset"),
            new PostalMatch("2080", "Ariana", "Ariana Ville", 36.8665, 10.1647, "local_dataset"),
            new PostalMatch("2036", "Ariana", "La Soukra", 36.8602, 10.2420, "local_dataset"),
            new PostalMatch("2070", "Tunis", "La Marsa", 36.8782, 10.3247, "local_dataset"),
            new PostalMatch("2016", "Tunis", "Carthage", 36.8531, 10.3233, "local_dataset"),
            new PostalMatch("2013", "Ben Arous", "Ben Arous", 36.7531, 10.2189, "local_dataset"),
            new PostalMatch("2040", "Ben Arous", "Rades", 36.7681, 10.2753, "local_dataset"),
            new PostalMatch("2010", "Manouba", "Manouba", 36.8081, 10.0972, "local_dataset"),
            new PostalMatch("4000", "Sousse", "Sousse Medina", 35.8256, 10.6369, "local_dataset"),
            new PostalMatch("3000", "Sfax", "Sfax Ville", 34.7406, 10.7603, "local_dataset")
    );

    public VercelPostalLookupSource(QueueApiSource api) {
        this.api = api;
    }

    @Override
    public AppResult<List<PostalMatch>> lookup(String query) {
        String q = query != null ? query.trim() : "";
        if (q.length() < 2) {
            return AppResult.error("INVALID_QUERY", "Enter at least 2 characters.");
        }
        AppResult<JsonObject> remote = api.get("/api/postal/lookup?q=" + Uri.encode(q));
        if (remote.isSuccess() && remote.data != null && remote.data.has("results")) {
            JsonArray arr = remote.data.getAsJsonArray("results");
            List<PostalMatch> out = new ArrayList<>();
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) {
                    continue;
                }
                JsonObject o = el.getAsJsonObject();
                out.add(new PostalMatch(
                        optString(o, "postalCode"),
                        optString(o, "governorate"),
                        optString(o, "locality"),
                        o.has("lat") ? o.get("lat").getAsDouble() : 36.8002,
                        o.has("lng") ? o.get("lng").getAsDouble() : 10.1815,
                        optString(o, "source")
                ));
            }
            if (!out.isEmpty()) {
                return AppResult.success(out);
            }
        }
        // Offline / pre-deploy fallback to the exact same bundled Tunisian dataset
        String qNorm = normalize(q);
        List<PostalMatch> matches = new ArrayList<>();
        for (PostalMatch entry : LOCAL_FALLBACK) {
            if (normalize(entry.postalCode).contains(qNorm)
                    || normalize(entry.locality).contains(qNorm)
                    || normalize(entry.governorate).contains(qNorm)) {
                matches.add(entry);
            }
        }
        return AppResult.success(matches);
    }

    private static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return Normalizer.normalize(raw.trim().toLowerCase(Locale.US), Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
    }

    private static String optString(JsonObject obj, String key) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : "";
    }
}
