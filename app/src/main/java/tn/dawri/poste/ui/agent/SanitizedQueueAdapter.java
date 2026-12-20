package tn.dawri.poste.ui.agent;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import tn.dawri.poste.databinding.ItemSanitizedQueueEntryBinding;
import tn.dawri.poste.domain.model.SanitizedQueueEntry;

public class SanitizedQueueAdapter extends RecyclerView.Adapter<SanitizedQueueAdapter.ViewHolder> {
    private List<SanitizedQueueEntry> items = new ArrayList<>();

    public void submitList(List<SanitizedQueueEntry> newItems) {
        this.items = newItems != null ? new ArrayList<>(newItems) : new ArrayList<>();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemSanitizedQueueEntryBinding.inflate(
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

    static final class ViewHolder extends RecyclerView.ViewHolder {
        private final ItemSanitizedQueueEntryBinding b;

        ViewHolder(ItemSanitizedQueueEntryBinding binding) {
            super(binding.getRoot());
            this.b = binding;
        }

        void bind(SanitizedQueueEntry e) {
            b.tvPosition.setText(String.valueOf(e.position));
            b.tvCode.setText(e.code);
            b.tvStatus.setText(e.status.name());
        }
    }
}
