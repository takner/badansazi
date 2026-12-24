package androidx.room.migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal abstract class Migration(val from: Int, val to: Int) {
    abstract fun migrate(db: SupportSQLiteDatabase)
}
