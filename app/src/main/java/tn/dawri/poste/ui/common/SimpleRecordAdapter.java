package tn.dawri.poste.ui.common;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import tn.dawri.poste.databinding.ItemSimpleRecordBinding;

public class SimpleRecordAdapter extends RecyclerView.Adapter<SimpleRecordAdapter.ViewHolder> {
    public static final class Row {
        public final String id;
        public final String title;
        public final String subtitle;
        public final String badge;
        public final String time;

        public Row(String id, String title, String subtitle, String badge, String time) {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
            this.badge = badge;
            this.time = time;
        }
    }

    public interface ClickListener {
        void onClick(Row row);
    }

    @Nullable
    private final ClickListener listener;
    private List<Row> items = new ArrayList<>();

    public SimpleRecordAdapter(@Nullable ClickListener listener) {
        this.listener = listener;
    }

    public void submitList(List<Row> rows) {
        this.items = rows != null ? new ArrayList<>(rows) : new ArrayList<>();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemSimpleRecordBinding.inflate(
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
        private final ItemSimpleRecordBinding b;

        ViewHolder(ItemSimpleRecordBinding binding) {
            super(binding.getRoot());
            this.b = binding;
        }

        void bind(Row row) {
            b.tvTitle.setText(row.title);
            b.tvSubtitle.setText(row.subtitle);
            b.tvBadge.setText(row.badge);
            b.tvTime.setText(row.time);
            b.getRoot().setOnClickListener(v -> {
                if (listener != null) {
                    listener.onClick(row);
                }
            });
        }
    }
}
