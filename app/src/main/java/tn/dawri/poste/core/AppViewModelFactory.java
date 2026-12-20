package tn.dawri.poste.core;

import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import tn.dawri.poste.ui.admin.AdminBranchesViewModel;
import tn.dawri.poste.ui.agent.AgentViewModel;
import tn.dawri.poste.ui.auth.AuthViewModel;
import tn.dawri.poste.ui.customer.CustomerHomeViewModel;
import tn.dawri.poste.ui.customer.TicketViewModel;

public class AppViewModelFactory implements ViewModelProvider.Factory {
    private final AppContainer container;

    public AppViewModelFactory(AppContainer container) {
        this.container = container;
    }

    @NonNull
    @Override
    @SuppressWarnings("unchecked")
    public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
        if (modelClass.isAssignableFrom(AuthViewModel.class)) {
            return (T) new AuthViewModel(container.authRepository());
        }
        if (modelClass.isAssignableFrom(CustomerHomeViewModel.class)) {
            return (T) new CustomerHomeViewModel(
                    container.branchRepository(),
                    container.locationSource(),
                    container.authSource()
            );
        }
        if (modelClass.isAssignableFrom(AdminBranchesViewModel.class)) {
            return (T) new AdminBranchesViewModel(
                    container.branchRepository(),
                    container.postalLookupSource(),
                    container.executors()
            );
        }
        if (modelClass.isAssignableFrom(TicketViewModel.class)) {
            return (T) new TicketViewModel(
                    container.ticketRepository(),
                    container.authSource(),
                    container.locationSource(),
                    container.executors()
            );
        }
        if (modelClass.isAssignableFrom(AgentViewModel.class)) {
            return (T) new AgentViewModel(
                    container.agentRepository(),
                    container.branchRepository(),
                    container.executors()
            );
        }
        throw new IllegalArgumentException("Unknown ViewModel class: " + modelClass.getName());
    }
}
