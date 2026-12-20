package tn.dawri.poste.ui.common;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;

import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.databinding.FragmentRoleShellBinding;

public abstract class BaseRoleShellFragment extends Fragment {
    private FragmentRoleShellBinding binding;

    @StringRes
    protected abstract int getTitleRes();

    @StringRes
    protected abstract int getSubtitleRes();

    @StringRes
    protected abstract int getNoteRes();

    @StringRes
    protected abstract int getBadgeRes();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentRoleShellBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.shellHero);
        binding.tvRoleChip.setText(getBadgeRes());
        binding.tvShellTitle.setText(getTitleRes());
        binding.tvShellSubtitle.setText(getSubtitleRes());
        binding.tvShellNote.setText(getNoteRes());
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
