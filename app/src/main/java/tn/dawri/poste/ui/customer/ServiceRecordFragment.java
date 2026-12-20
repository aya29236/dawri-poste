package tn.dawri.poste.ui.customer;

import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import tn.dawri.poste.BuildConfig;
import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.R;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.DateTimeUtils;
import tn.dawri.poste.core.IntentUtils;
import tn.dawri.poste.core.QrUtils;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.databinding.FragmentServiceRecordBinding;

public class ServiceRecordFragment extends Fragment {
    private FragmentServiceRecordBinding binding;
    private String signedPayload = "";
    private String verifyUrl = "";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentServiceRecordBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.recordHero);

        Bundle args = getArguments() != null ? getArguments() : new Bundle();
        String refCode = args.getString("referenceCode", "");
        String branchName = args.getString("branchName", "");
        String serviceName = args.getString("serviceName", "");
        String ticketCode = args.getString("ticketCode", "");
        String outcome = args.getString("outcome", "");
        String reason = args.getString("failureReason", "");
        long endedAt = args.getLong("endedAtMs", 0L);
        signedPayload = args.getString("signedPayload", "");

        String baseUrl = BuildConfig.VERCEL_API_BASE_URL;
        if (baseUrl.endsWith("/")) baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        verifyUrl = baseUrl + "/api/records/verify?payload=" + Uri.encode(signedPayload);

        binding.tvRefCode.setText(refCode);
        String summary = ticketCode + " · " + outcome + "\n"
                + branchName + " — " + serviceName + "\n"
                + DateTimeUtils.formatDateKey(endedAt) + " " + DateTimeUtils.formatTimeHHmm(endedAt)
                + (reason != null && !reason.isEmpty() ? "\n" + reason : "");
        binding.tvDetails.setText(summary);

        Bitmap qr = QrUtils.generateQrBitmap(verifyUrl, 512);
        if (qr != null) {
            binding.ivRecordQr.setImageBitmap(qr);
        }

        binding.btnBack.setOnClickListener(v -> NavHostFragment.findNavController(this).popBackStack());
        binding.btnShareRecord.setOnClickListener(v -> IntentUtils.shareText(
                requireContext(), refCode, refCode + "\n" + verifyUrl
        ));
        binding.btnVerifyOnline.setOnClickListener(v -> verifyOnline());
    }

    private void verifyOnline() {
        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        binding.btnVerifyOnline.setEnabled(false);
        container.executors().io().execute(() -> {
            boolean valid = false;
            try {
                OkHttpClient client = new OkHttpClient();
                Request req = new Request.Builder().url(verifyUrl).get().build();
                try (Response resp = client.newCall(req).execute()) {
                    if (resp.isSuccessful() && resp.body() != null) {
                        JsonObject obj = JsonParser.parseString(resp.body().string()).getAsJsonObject();
                        valid = obj.has("valid") && obj.get("valid").getAsBoolean();
                    }
                }
            } catch (IOException | RuntimeException ignored) {
                valid = false;
            }
            final boolean isValid = valid;
            container.executors().postToMain(() -> {
                if (binding == null) return;
                binding.btnVerifyOnline.setEnabled(true);
                binding.tvVerifyStatus.setVisibility(View.VISIBLE);
                binding.tvVerifyStatus.setText(isValid ? R.string.record_verified_ok : R.string.record_verified_fail);
                binding.tvVerifyStatus.setTextColor(ContextCompat.getColor(
                        requireContext(), isValid ? R.color.status_available : R.color.status_unavailable
                ));
            });
        });
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
