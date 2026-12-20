package tn.dawri.poste.ui.auth;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import tn.dawri.poste.R;
import tn.dawri.poste.core.UiState;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.databinding.FragmentLoginBinding;

public class LoginFragment extends Fragment {
    private FragmentLoginBinding binding;
    private AuthViewModel viewModel;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentLoginBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.loginHero);

        viewModel = new ViewModelProvider(requireActivity()).get(AuthViewModel.class);
        viewModel.clearState();

        if (!viewModel.isFirebaseConfigured()) {
            binding.tvConfigBanner.setVisibility(View.VISIBLE);
        }

        binding.btnSignIn.setOnClickListener(v -> {
            String email = binding.etEmail.getText() != null ? binding.etEmail.getText().toString() : "";
            String pass = binding.etPassword.getText() != null ? binding.etPassword.getText().toString() : "";
            viewModel.signIn(email, pass);
        });

        binding.btnGoRegister.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.action_login_to_register));

        viewModel.observeAuthState().observe(getViewLifecycleOwner(), state -> {
            boolean loading = state.status == UiState.Status.LOADING;
            binding.progressAuth.setVisibility(loading ? View.VISIBLE : View.GONE);
            binding.btnSignIn.setEnabled(!loading);

            if (state.status == UiState.Status.ERROR) {
                binding.tvError.setVisibility(View.VISIBLE);
                binding.tvError.setText(mapErrorMessage(state.message));
            } else {
                binding.tvError.setVisibility(View.GONE);
            }
        });
    }

    private String mapErrorMessage(@Nullable String raw) {
        if ("EMPTY_FIELDS".equals(raw)) {
            return getString(R.string.err_empty_fields);
        }
        if ("INVALID_EMAIL".equals(raw)) {
            return getString(R.string.err_invalid_email);
        }
        return raw != null ? raw : getString(R.string.err_empty_fields);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
