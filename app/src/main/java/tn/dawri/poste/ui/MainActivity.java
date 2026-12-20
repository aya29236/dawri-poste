package tn.dawri.poste.ui;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.NavGraph;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.NavigationUI;

import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.R;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.AppViewModelFactory;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.databinding.ActivityMainBinding;
import tn.dawri.poste.domain.model.AuthSession;
import tn.dawri.poste.domain.model.UserRole;
import tn.dawri.poste.notification.DawriMessagingService;
import tn.dawri.poste.ui.auth.AuthViewModel;
import tn.dawri.poste.work.SyncScheduler;

public class MainActivity extends AppCompatActivity {
    private ActivityMainBinding binding;
    private NavController navController;
    private AuthViewModel authViewModel;
    private String currentGraphTag = "";
    private ActivityResultLauncher<String> notifPermissionLauncher;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);

        notifPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> { /* handled gracefully */ }
        );

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        WindowInsetsHelper.applyBottomInsetPadding(binding.bottomNav);

        NavHostFragment navHost = (NavHostFragment) getSupportFragmentManager()
                .findFragmentById(R.id.nav_host_fragment);
        if (navHost == null) {
            throw new IllegalStateException("NavHostFragment missing from activity_main.xml");
        }
        navController = navHost.getNavController();

        AppContainer container = ((DawriPosteApp) getApplication()).getContainer();
        authViewModel = new ViewModelProvider(this, new AppViewModelFactory(container)).get(AuthViewModel.class);

        if (savedInstanceState == null) {
            applyAuthGraph();
        }

        authViewModel.observeSession().observe(this, this::handleSessionChanged);
    }

    private void handleSessionChanged(@Nullable AuthSession session) {
        if (session == null) {
            if (!"auth".equals(currentGraphTag)) {
                applyAuthGraph();
            }
            return;
        }
        requestNotificationPermissionIfNeeded();
        registerCurrentFcmToken();
        SyncScheduler.schedulePendingSync(this);

        UserRole role = session.getRole();
        if (role == UserRole.ADMIN) {
            applyRoleGraph("admin", R.navigation.nav_admin, R.menu.menu_admin_bottom);
        } else if (role == UserRole.AGENT) {
            applyRoleGraph("agent", R.navigation.nav_agent, R.menu.menu_agent_bottom);
        } else {
            applyRoleGraph("customer", R.navigation.nav_customer, R.menu.menu_customer_bottom);
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }

    private void registerCurrentFcmToken() {
        if (FirebaseApp.getApps(this).isEmpty()) {
            return;
        }
        FirebaseMessaging.getInstance().getToken()
                .addOnSuccessListener(token -> DawriMessagingService.registerTokenIfSignedIn(this, token));
    }

    private void applyAuthGraph() {
        currentGraphTag = "auth";
        binding.bottomNav.setVisibility(View.GONE);
        binding.bottomNav.getMenu().clear();
        NavGraph graph = navController.getNavInflater().inflate(R.navigation.nav_auth);
        navController.setGraph(graph);
    }

    private void applyRoleGraph(String tag, int navResId, int menuResId) {
        if (tag.equals(currentGraphTag)) {
            return;
        }
        currentGraphTag = tag;
        NavGraph graph = navController.getNavInflater().inflate(navResId);
        navController.setGraph(graph);
        binding.bottomNav.getMenu().clear();
        binding.bottomNav.inflateMenu(menuResId);
        binding.bottomNav.setVisibility(View.VISIBLE);
        NavigationUI.setupWithNavController(binding.bottomNav, navController);
    }
}
