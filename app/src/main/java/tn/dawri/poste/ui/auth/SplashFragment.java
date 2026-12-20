package tn.dawri.poste.ui.auth;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import tn.dawri.poste.R;
import tn.dawri.poste.databinding.FragmentSplashBinding;

public class SplashFragment extends Fragment {
    private FragmentSplashBinding binding;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingNav;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentSplashBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        binding.splashBrand.setAlpha(0f);
        binding.splashBrand.setScaleX(0.92f);
        binding.splashBrand.setScaleY(0.92f);
        binding.splashBrand.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(550)
                .start();

        AuthViewModel vm = new ViewModelProvider(requireActivity()).get(AuthViewModel.class);
        vm.checkExistingSession();

        pendingNav = () -> {
            if (!isAdded()) {
                return;
            }
            if (vm.observeSession().getValue() == null) {
                NavHostFragment.findNavController(this).navigate(R.id.action_splash_to_login);
            }
        };
        handler.postDelayed(pendingNav, 900);
    }

    @Override
    public void onDestroyView() {
        if (pendingNav != null) {
            handler.removeCallbacks(pendingNav);
            pendingNav = null;
        }
        binding = null;
        super.onDestroyView();
    }
}
