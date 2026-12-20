package tn.dawri.poste.ui.admin;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import tn.dawri.poste.R;
import tn.dawri.poste.data.local.entity.BranchEntity;
import tn.dawri.poste.databinding.ItemAdminBranchBinding;

public class AdminBranchAdapter extends RecyclerView.Adapter<AdminBranchAdapter.ViewHolder> {
    public interface Listener {
        void onEdit(BranchEntity branch);
        void onViewQr(BranchEntity branch);
    }

    private final Listener listener;
    private List<BranchEntity> items = new ArrayList<>();

    public AdminBranchAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submitList(List<BranchEntity> newItems) {
        this.items = newItems != null ? new ArrayList<>(newItems) : new ArrayList<>();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemAdminBranchBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false
        ));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    final class ViewHolder extends RecyclerView.ViewHolder {
        private final ItemAdminBranchBinding b;

        ViewHolder(ItemAdminBranchBinding binding) {
            super(binding.getRoot());
            this.b = binding;
        }

        void bind(BranchEntity branch) {
            b.tvName.setText(branch.name);
            b.tvAddress.setText(branch.address);
            b.tvCoords.setText(b.getRoot().getContext().getString(R.string.branch_coords_fmt, branch.lat, branch.lng));
            b.btnEdit.setOnClickListener(v -> listener.onEdit(branch));
            b.btnQr.setOnClickListener(v -> listener.onViewQr(branch));
        }
    }
}
