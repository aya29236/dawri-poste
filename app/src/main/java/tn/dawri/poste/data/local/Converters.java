package tn.dawri.poste.data.local;

import androidx.room.TypeConverter;

import tn.dawri.poste.domain.model.PendingActionType;
import tn.dawri.poste.domain.model.ServiceStatus;
import tn.dawri.poste.domain.model.TicketStatus;

public final class Converters {
    private Converters() {}

    @TypeConverter
    public static String fromPendingActionType(PendingActionType type) {
        return type == null ? null : type.name();
    }

    @TypeConverter
    public static PendingActionType toPendingActionType(String raw) {
        return raw == null ? null : PendingActionType.valueOf(raw);
    }

    @TypeConverter
    public static String fromServiceStatus(ServiceStatus status) {
        return status == null ? ServiceStatus.UNCONFIRMED.name() : status.name();
    }

    @TypeConverter
    public static ServiceStatus toServiceStatus(String raw) {
        return ServiceStatus.fromString(raw);
    }

    @TypeConverter
    public static String fromTicketStatus(TicketStatus status) {
        return status == null ? TicketStatus.WAITING.name() : status.name();
    }

    @TypeConverter
    public static TicketStatus toTicketStatus(String raw) {
        return TicketStatus.fromString(raw);
    }
}
