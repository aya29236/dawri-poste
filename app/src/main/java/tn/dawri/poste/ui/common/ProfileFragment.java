package tn.dawri.poste.ui.common;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.firebase.firestore.ListenerRegistration;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.R;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.ImageUtils;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.databinding.FragmentProfileBinding;
import tn.dawri.poste.domain.model.UserRole;
import tn.dawri.poste.ui.auth.AuthViewModel;

public class ProfileFragment extends Fragment {
    private FragmentProfileBinding binding;
    @Nullable
    private String pendingPhotoBase64;
    private String selectedLang = "en";
    @Nullable
    private ListenerRegistration profileListener;
    private ActivityResultLauncher<PickVisualMediaRequest> photoPicker;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        photoPicker = registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
            if (uri == null || !isAdded()) return;
            AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
            container.executors().io().execute(() -> {
                String b64 = ImageUtils.uriToThumbnailBase64(requireContext().getContentResolver(), uri);
                container.executors().postToMain(() -> {
                    if (binding == null) return;
                    if (b64 == null) {
                        Toast.makeText(requireContext(), R.string.photo_too_large, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    pendingPhotoBase64 = b64;
                    Bitmap bm = ImageUtils.base64ToBitmap(b64);
                    if (bm != null) {
                        binding.ivAvatar.setImageBitmap(bm);
                    }
                });
            });
        });
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentProfileBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.profileHero);

        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        AuthViewModel vm = new ViewModelProvider(requireActivity()).get(AuthViewModel.class);
        String uid = container.authSource().getCurrentUid();

        LocaleListCompat locales = AppCompatDelegate.getApplicationLocales();
        selectedLang = locales.isEmpty() ? "en" : locales.get(0).getLanguage();
        syncLangChips();

        binding.chipLangEn.setOnClickListener(v -> applyLanguage("en", uid, container));
        binding.chipLangFr.setOnClickListener(v -> applyLanguage("fr", uid, container));
        binding.chipLangAr.setOnClickListener(v -> applyLanguage("ar", uid, container));

        binding.btnChangePhoto.setOnClickListener(v -> photoPicker.launch(
                new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build()
        ));

        vm.observeSession().observe(getViewLifecycleOwner(), session -> {
            if (session == null) return;
            binding.tvProfileName.setText(session.getDisplayName());
            binding.tvProfileEmail.setText(session.getEmail());
            binding.tvProfileRole.setText(roleLabel(session.getRole()));
        });

        if (uid != null) {
            profileListener = container.userRepository().syncUserProfile(uid);
            container.userRepository().observeUser(uid).observe(getViewLifecycleOwner(), user -> {
                if (user == null) return;
                if (binding.etDisplayName.getText() == null || binding.etDisplayName.getText().length() == 0) {
                    binding.etDisplayName.setText(user.displayName);
                }
                if (binding.etPhone.getText() == null || binding.etPhone.getText().length() == 0) {
                    binding.etPhone.setText(user.phone);
                }
                if (pendingPhotoBase64 == null && user.photoBase64 != null) {
                    Bitmap bm = ImageUtils.base64ToBitmap(user.photoBase64);
                    if (bm != null) binding.ivAvatar.setImageBitmap(bm);
                }
            });

            container.userRepository().observePendingSyncCount().observe(getViewLifecycleOwner(), count -> {
                int c = count != null ? count : 0;
                binding.tvPendingSync.setVisibility(c > 0 ? View.VISIBLE : View.GONE);
                if (c > 0) {
                    binding.tvPendingSync.setText(getString(R.string.profile_sync_pending_fmt, c));
                }
            });

            binding.btnSaveProfile.setOnClickListener(v -> {
                String name = binding.etDisplayName.getText() != null ? binding.etDisplayName.getText().toString().trim() : "";
                String phone = binding.etPhone.getText() != null ? binding.etPhone.getText().toString().trim() : "";
                if (name.isEmpty()) {
                    Toast.makeText(requireContext(), R.string.err_empty_fields, Toast.LENGTH_SHORT).show();
                    return;
                }
                container.userRepository().updateProfile(uid, name, phone, pendingPhotoBase64);
                container.userRepository().updatePreferences(uid, selectedLang, binding.switchPush.isChecked(), "system");
                binding.tvProfileName.setText(name);
                Toast.makeText(requireContext(), R.string.profile_saved_msg, Toast.LENGTH_SHORT).show();
            });
        }

        binding.btnSignOut.setOnClickListener(v -> vm.signOut());
    }

    private void applyLanguage(String lang, @Nullable String uid, AppContainer container) {
        selectedLang = lang;
        syncLangChips();
        if (uid != null) {
            container.userRepository().updatePreferences(uid, lang, binding.switchPush.isChecked(), "system");
        }
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang));
    }

    private void syncLangChips() {
        binding.chipLangEn.setChecked("en".equals(selectedLang));
        binding.chipLangFr.setChecked("fr".equals(selectedLang));
        binding.chipLangAr.setChecked("ar".equals(selectedLang));
    }

    private String roleLabel(UserRole role) {
        if (role == UserRole.ADMIN) return getString(R.string.role_admin);
        if (role == UserRole.AGENT) return getString(R.string.role_agent);
        return getString(R.string.role_customer);
    }

    @Override
    public void onDestroyView() {
        if (profileListener != null) {
            profileListener.remove();
            profileListener = null;
        }
        binding = null;
        super.onDestroyView();
    }
}
