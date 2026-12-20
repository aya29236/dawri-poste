package tn.dawri.poste.core;

import android.content.Context;

import androidx.annotation.Nullable;

import com.google.firebase.FirebaseApp;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.MemoryCacheSettings;
import com.google.gson.Gson;

import tn.dawri.poste.data.local.DawriDatabase;
import tn.dawri.poste.data.remote.AgentFirestoreSource;
import tn.dawri.poste.data.remote.AuthSource;
import tn.dawri.poste.data.remote.BranchFirestoreSource;
import tn.dawri.poste.data.remote.FirebaseAuthSource;
import tn.dawri.poste.data.remote.HybridLocationSource;
import tn.dawri.poste.data.remote.LocationSource;
import tn.dawri.poste.data.remote.PostalLookupSource;
import tn.dawri.poste.data.remote.QueueApiSource;
import tn.dawri.poste.data.remote.TicketFirestoreSource;
import tn.dawri.poste.data.remote.VercelApiClient;
import tn.dawri.poste.data.remote.VercelPostalLookupSource;
import tn.dawri.poste.data.repository.AdminRepository;
import tn.dawri.poste.data.repository.AgentRepository;
import tn.dawri.poste.data.repository.AuthRepository;
import tn.dawri.poste.data.repository.BranchRepository;
import tn.dawri.poste.data.repository.TicketRepository;
import tn.dawri.poste.data.repository.UserRepository;

/**
 * Manual dependency injection container anchored to Application lifecycle.
 */
public class AppContainer {
    private final ExecutorProvider executors;
    private final Gson gson;
    private final DawriDatabase database;
    @Nullable
    private final FirebaseFirestore firestore;
    private final AuthSource authSource;
    private final QueueApiSource queueApiSource;
    private final LocationSource locationSource;
    private final PostalLookupSource postalLookupSource;
    private final BranchFirestoreSource branchFirestoreSource;
    private final TicketFirestoreSource ticketFirestoreSource;
    private final AgentFirestoreSource agentFirestoreSource;
    private final AuthRepository authRepository;
    private final BranchRepository branchRepository;
    private final TicketRepository ticketRepository;
    private final AgentRepository agentRepository;
    private final UserRepository userRepository;
    private final AdminRepository adminRepository;

    public AppContainer(Context context) {
        Context appContext = context.getApplicationContext();
        this.executors = new ExecutorProvider();
        this.gson = new Gson();
        this.database = DawriDatabase.getInstance(appContext);

        FirebaseFirestore configuredFirestore = null;
        if (!FirebaseApp.getApps(appContext).isEmpty()) {
            configuredFirestore = FirebaseFirestore.getInstance();
            // Memory-only cache so Room SQLite is the single offline persistence layer.
            FirebaseFirestoreSettings settings = new FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                    .build();
            configuredFirestore.setFirestoreSettings(settings);
        }
        this.firestore = configuredFirestore;

        this.authSource = new FirebaseAuthSource(appContext, this.firestore);
        this.queueApiSource = new VercelApiClient(this.authSource, this.gson);
        this.locationSource = new HybridLocationSource(appContext);
        this.postalLookupSource = new VercelPostalLookupSource(this.queueApiSource);
        this.branchFirestoreSource = new BranchFirestoreSource(this.firestore, this.gson);
        this.ticketFirestoreSource = new TicketFirestoreSource(this.firestore);
        this.agentFirestoreSource = new AgentFirestoreSource(this.firestore);
        this.authRepository = new AuthRepository(
                this.authSource,
                this.database.userDao(),
                this.database.ticketDao(),
                this.database.pendingActionDao(),
                this.executors
        );
        this.branchRepository = new BranchRepository(
                appContext,
                this.database.branchDao(),
                this.database.pendingActionDao(),
                this.branchFirestoreSource,
                this.queueApiSource,
                this.executors
        );
        this.ticketRepository = new TicketRepository(
                this.database.ticketDao(),
                this.ticketFirestoreSource,
                this.queueApiSource,
                this.executors
        );
        this.agentRepository = new AgentRepository(this.agentFirestoreSource, this.queueApiSource);
        this.userRepository = new UserRepository(
                appContext,
                this.database.userDao(),
                this.database.pendingActionDao(),
                this.firestore,
                this.gson,
                this.executors
        );
        this.adminRepository = new AdminRepository(this.firestore, this.queueApiSource);
    }

    public ExecutorProvider executors() { return executors; }
    public Gson gson() { return gson; }
    public DawriDatabase database() { return database; }
    @Nullable public FirebaseFirestore firestore() { return firestore; }
    public AuthSource authSource() { return authSource; }
    public QueueApiSource queueApiSource() { return queueApiSource; }
    public LocationSource locationSource() { return locationSource; }
    public PostalLookupSource postalLookupSource() { return postalLookupSource; }
    public BranchFirestoreSource branchFirestoreSource() { return branchFirestoreSource; }
    public TicketFirestoreSource ticketFirestoreSource() { return ticketFirestoreSource; }
    public AgentFirestoreSource agentFirestoreSource() { return agentFirestoreSource; }
    public AuthRepository authRepository() { return authRepository; }
    public BranchRepository branchRepository() { return branchRepository; }
    public TicketRepository ticketRepository() { return ticketRepository; }
    public AgentRepository agentRepository() { return agentRepository; }
    public UserRepository userRepository() { return userRepository; }
    public AdminRepository adminRepository() { return adminRepository; }
}
