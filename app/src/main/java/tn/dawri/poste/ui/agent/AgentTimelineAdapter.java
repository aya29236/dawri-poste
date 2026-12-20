package tn.dawri.poste.ui.agent;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import tn.dawri.poste.R;
import tn.dawri.poste.core.DateTimeUtils;
import tn.dawri.poste.data.local.entity.ServiceEntity;
import tn.dawri.poste.databinding.ItemAgentTimelineBinding;
import tn.dawri.poste.domain.model.ServiceStatus;
import tn.dawri.poste.ui.common.StatusBadgeHelper;

public class AgentTimelineAdapter extends RecyclerView.Adapter<AgentTimelineAdapter.ViewHolder> {
    public interface PublishListener {
        void onPublish(ServiceEntity service, ServiceStatus primaryStatus, List<ServiceStatus> slots);
    }

    private final PublishListener listener;
    private List<ServiceEntity> items = new ArrayList<>();
    private final Map<String, ServiceStatus[]> draftSlots = new HashMap<>();

    public AgentTimelineAdapter(PublishListener listener) {
        this.listener = listener;
    }

    public void submitList(List<ServiceEntity> newItems) {
        this.items = newItems != null ? new ArrayList<>(newItems) : new ArrayList<>();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemAgentTimelineBinding.inflate(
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
        private final ItemAgentTimelineBinding b;

        ViewHolder(ItemAgentTimelineBinding binding) {
            super(binding.getRoot());
            this.b = binding;
        }

        void bind(ServiceEntity s) {
            Context ctx = b.getRoot().getContext();
            ServiceStatus effective = DateTimeUtils.computeEffectiveStatus(
                    s.status, s.lastConfirmedAtMs, System.currentTimeMillis()
            );
            b.tvServiceName.setText(s.name);
            b.tvLastConfirmed.setText(ctx.getString(R.string.last_confirmed_at, DateTimeUtils.formatTimeHHmm(s.lastConfirmedAtMs)));
            StatusBadgeHelper.bind(b.statusPill, b.ivStatusIcon, b.tvStatusLabel, effective);

            ServiceStatus[] slots = draftSlots.get(s.serviceId);
            if (slots == null) {
                slots = parseSlots(s.timelineSlotsJson, s.status);
                draftSlots.put(s.serviceId, slots);
            }

            Button[] buttons = {b.btnSlot1, b.btnSlot2, b.btnSlot3, b.btnSlot4};
            for (int i = 0; i < 4; i++) {
                final int idx = i;
                applySlotColor(ctx, buttons[i], slots[i]);
                buttons[i].setOnClickListener(v -> {
                    ServiceStatus[] current = draftSlots.get(s.serviceId);
                    current[idx] = nextStatus(current[idx]);
                    applySlotColor(ctx, buttons[idx], current[idx]);
                });
            }

            b.btnPublish.setOnClickListener(v -> {
                ServiceStatus[] current = draftSlots.get(s.serviceId);
                listener.onPublish(s, current[0], Arrays.asList(current));
            });
        }

        private ServiceStatus[] parseSlots(String raw, ServiceStatus fallback) {
            ServiceStatus base = fallback == ServiceStatus.UNCONFIRMED ? ServiceStatus.AVAILABLE : fallback;
            ServiceStatus[] out = {base, base, base, base};
            try {
                JsonArray arr = JsonParser.parseString(raw != null ? raw : "[]").getAsJsonArray();
                for (int i = 0; i < Math.min(4, arr.size()); i++) {
                    ServiceStatus parsed = ServiceStatus.fromString(arr.get(i).getAsString());
                    out[i] = parsed == ServiceStatus.UNCONFIRMED ? base : parsed;
                }
            } catch (RuntimeException ignored) { /* keep base */ }
            return out;
        }

        private ServiceStatus nextStatus(ServiceStatus st) {
            if (st == ServiceStatus.AVAILABLE) return ServiceStatus.LIMITED;
            if (st == ServiceStatus.LIMITED) return ServiceStatus.UNAVAILABLE;
            return ServiceStatus.AVAILABLE;
        }

        private void applySlotColor(Context ctx, Button btn, ServiceStatus st) {
            int colorRes;
            if (st == ServiceStatus.AVAILABLE) {
                colorRes = R.color.status_available;
            } else if (st == ServiceStatus.LIMITED) {
                colorRes = R.color.status_limited;
            } else {
                colorRes = R.color.status_unavailable;
            }
            btn.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(ctx, colorRes)));
        }
    }
}
