package tn.dawri.poste.ui.customer;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import tn.dawri.poste.R;
import tn.dawri.poste.core.DateTimeUtils;
import tn.dawri.poste.core.GeohashUtils;
import tn.dawri.poste.databinding.ItemBranchCardBinding;
import tn.dawri.poste.domain.model.BranchDisplayItem;
import tn.dawri.poste.ui.common.StatusBadgeHelper;

public class BranchCardAdapter extends RecyclerView.Adapter<BranchCardAdapter.ViewHolder> {
    public interface Listener {
        void onBranchClick(BranchDisplayItem item);
        void onFavoriteToggle(BranchDisplayItem item);
    }

    private final Listener listener;
    private List<BranchDisplayItem> items = new ArrayList<>();

    public BranchCardAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submitList(List<BranchDisplayItem> newItems) {
        this.items = newItems != null ? new ArrayList<>(newItems) : new ArrayList<>();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemBranchCardBinding binding = ItemBranchCardBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false
        );
        return new ViewHolder(binding);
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
        private final ItemBranchCardBinding b;

        ViewHolder(ItemBranchCardBinding binding) {
            super(binding.getRoot());
            this.b = binding;
        }

        void bind(BranchDisplayItem item) {
            b.tvBranchName.setText(item.branch.name);
            b.tvBranchAddress.setText(item.branch.address);
            b.tvFastestBadge.setVisibility(item.recommendedFastest ? View.VISIBLE : View.GONE);

            StatusBadgeHelper.bind(b.statusPill, b.ivStatusIcon, b.tvStatusLabel, item.effectiveStatus);

            b.tvWaitTime.setText(b.getRoot().getContext().getString(R.string.wait_minutes_fmt, item.queueWaitMinutes));
            b.tvDistance.setText(item.distanceMeters >= 0
                    ? GeohashUtils.formatDistance(item.distanceMeters)
                    : b.getRoot().getContext().getString(R.string.travel_minutes_fmt, item.travelMinutes));

            String hhmm = DateTimeUtils.formatTimeHHmm(item.lastConfirmedAtMs);
            b.tvLastConfirmed.setText(b.getRoot().getContext().getString(R.string.last_confirmed_at, hhmm));

            b.btnFavorite.setImageResource(item.favorite ? R.drawable.ic_favorite_filled : R.drawable.ic_favorite_border);
            b.btnFavorite.setOnClickListener(v -> listener.onFavoriteToggle(item));
            b.getRoot().setOnClickListener(v -> listener.onBranchClick(item));
        }
    }
}
