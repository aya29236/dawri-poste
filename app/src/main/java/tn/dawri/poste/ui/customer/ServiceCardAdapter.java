package tn.dawri.poste.ui.customer;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

import tn.dawri.poste.R;
import tn.dawri.poste.core.DateTimeUtils;
import tn.dawri.poste.databinding.ItemServiceCardBinding;
import tn.dawri.poste.data.local.entity.ServiceEntity;
import tn.dawri.poste.domain.model.ServiceStatus;
import tn.dawri.poste.ui.common.StatusBadgeHelper;

public class ServiceCardAdapter extends RecyclerView.Adapter<ServiceCardAdapter.ViewHolder> {
    public interface Listener {
        void onJoinClicked(ServiceEntity service, ServiceStatus effectiveStatus);
    }

    private final Listener listener;
    private List<ServiceEntity> items = new ArrayList<>();

    public ServiceCardAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submitList(List<ServiceEntity> newItems) {
        this.items = newItems != null ? new ArrayList<>(newItems) : new ArrayList<>();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemServiceCardBinding.inflate(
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
        private final ItemServiceCardBinding b;

        ViewHolder(ItemServiceCardBinding binding) {
            super(binding.getRoot());
            this.b = binding;
        }

        void bind(ServiceEntity s) {
            long nowMs = System.currentTimeMillis();
            ServiceStatus effective = DateTimeUtils.computeEffectiveStatus(s.status, s.lastConfirmedAtMs, nowMs);
            Context ctx = b.getRoot().getContext();

            b.tvServicePrefix.setText(s.ticketPrefix);
            b.tvServiceName.setText(s.name);
            b.tvLastConfirmed.setText(ctx.getString(
                    R.string.last_confirmed_at, DateTimeUtils.formatTimeHHmm(s.lastConfirmedAtMs)
            ));
            StatusBadgeHelper.bind(b.statusPill, b.ivStatusIcon, b.tvStatusLabel, effective);

            View[] slots = {b.slot1, b.slot2, b.slot3, b.slot4};
            JsonArray arr = parseSlots(s.timelineSlotsJson);
            for (int i = 0; i < slots.length; i++) {
                ServiceStatus slotStatus = effective == ServiceStatus.UNCONFIRMED
                        ? ServiceStatus.UNCONFIRMED
                        : (i < arr.size() ? ServiceStatus.fromString(arr.get(i).getAsString()) : effective);
                slots[i].setBackgroundTintList(ColorStateList.valueOf(colorFor(ctx, slotStatus)));
            }

            boolean canJoin = effective == ServiceStatus.AVAILABLE || effective == ServiceStatus.LIMITED;
            b.btnJoinQueue.setText(R.string.join_queue_cta_live);
            b.btnJoinQueue.setEnabled(canJoin);
            b.btnJoinQueue.setAlpha(canJoin ? 1f : 0.45f);
            b.btnJoinQueue.setOnClickListener(v -> listener.onJoinClicked(s, effective));
        }

        private JsonArray parseSlots(String raw) {
            try {
                return JsonParser.parseString(raw != null ? raw : "[]").getAsJsonArray();
            } catch (RuntimeException ignored) {
                return new JsonArray();
            }
        }

        private int colorFor(Context ctx, ServiceStatus status) {
            switch (status) {
                case AVAILABLE:
                    return ContextCompat.getColor(ctx, R.color.status_available);
                case LIMITED:
                    return ContextCompat.getColor(ctx, R.color.status_limited);
                case UNAVAILABLE:
                    return ContextCompat.getColor(ctx, R.color.status_unavailable);
                default:
                    return ContextCompat.getColor(ctx, R.color.status_unconfirmed);
            }
        }
    }
}
