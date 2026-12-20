package tn.dawri.poste.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

import tn.dawri.poste.data.local.entity.ServiceRecordEntity;
import tn.dawri.poste.data.local.entity.TicketEntity;

@Dao
public interface TicketDao {
    @Query("SELECT * FROM tickets WHERE ownerUid = :uid AND status IN ('WAITING','ARRIVAL_REQUIRED','CHECKED_IN','CALLED','IN_SERVICE','INTERRUPTED') ORDER BY joinedAtMs DESC")
    LiveData<List<TicketEntity>> observeActiveTickets(String uid);

    @Query("SELECT * FROM tickets WHERE ticketId = :ticketId LIMIT 1")
    LiveData<TicketEntity> observeTicket(String ticketId);

    @Query("SELECT * FROM service_records WHERE ownerUid = :uid ORDER BY endedAtMs DESC LIMIT 50")
    LiveData<List<ServiceRecordEntity>> observeServiceRecords(String uid);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertTicket(TicketEntity ticket);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertTickets(List<TicketEntity> tickets);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertRecords(List<ServiceRecordEntity> records);

    @Query("DELETE FROM tickets WHERE ownerUid = :uid")
    void clearTicketsForUser(String uid);
}
