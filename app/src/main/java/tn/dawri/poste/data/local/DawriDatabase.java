package tn.dawri.poste.data.local;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;

import tn.dawri.poste.data.local.dao.BranchDao;
import tn.dawri.poste.data.local.dao.PendingActionDao;
import tn.dawri.poste.data.local.dao.TicketDao;
import tn.dawri.poste.data.local.dao.UserDao;
import tn.dawri.poste.data.local.entity.BranchEntity;
import tn.dawri.poste.data.local.entity.FavoriteEntity;
import tn.dawri.poste.data.local.entity.NotificationEntity;
import tn.dawri.poste.data.local.entity.PendingActionEntity;
import tn.dawri.poste.data.local.entity.ServiceEntity;
import tn.dawri.poste.data.local.entity.ServiceRecordEntity;
import tn.dawri.poste.data.local.entity.TicketEntity;
import tn.dawri.poste.data.local.entity.UserEntity;

@Database(
        entities = {
                UserEntity.class,
                BranchEntity.class,
                ServiceEntity.class,
                TicketEntity.class,
                ServiceRecordEntity.class,
                FavoriteEntity.class,
                NotificationEntity.class,
                PendingActionEntity.class
        },
        version = 1,
        exportSchema = true
)
@TypeConverters(Converters.class)
public abstract class DawriDatabase extends RoomDatabase {
    private static final String DB_NAME = "dawri_poste.db";
    private static volatile DawriDatabase INSTANCE;

    public abstract UserDao userDao();
    public abstract BranchDao branchDao();
    public abstract TicketDao ticketDao();
    public abstract PendingActionDao pendingActionDao();

    public static DawriDatabase getInstance(Context context) {
        if (INSTANCE == null) {
            synchronized (DawriDatabase.class) {
                if (INSTANCE == null) {
                    INSTANCE = Room.databaseBuilder(
                                    context.getApplicationContext(),
                                    DawriDatabase.class,
                                    DB_NAME
                            )
                            .fallbackToDestructiveMigration(true)
                            .build();
                }
            }
        }
        return INSTANCE;
    }
}
