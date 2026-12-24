package tech.levian.body.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal val fromVersionFive = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE PastSchedule (firstDay TEXT PRIMARY KEY NOT NULL, schedule TEXT NOT NULL)")
        db.execSQL("CREATE TABLE FoodSettings (id INTEGER PRIMARY KEY NOT NULL, profile TEXT NOT NULL)")
        db.execSQL("CREATE TABLE FoodEdit (date TEXT PRIMARY KEY NOT NULL, profile TEXT NOT NULL, chosen INTEGER NOT NULL, dishes TEXT NOT NULL)")
        db.execSQL("CREATE TABLE MealEntry (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, date TEXT NOT NULL, meal INTEGER NOT NULL, dishId TEXT, dishName TEXT, note TEXT)")
        db.execSQL("CREATE TABLE PauseRow (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, kind TEXT NOT NULL, firstDay TEXT NOT NULL, lastDay TEXT NOT NULL)")
        db.execSQL("CREATE TABLE ReminderRow (id INTEGER PRIMARY KEY NOT NULL, settings TEXT NOT NULL)")
        db.execSQL("CREATE TABLE MoveRow (week TEXT PRIMARY KEY NOT NULL, date TEXT NOT NULL, completedCount INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE ReminderSent (date TEXT NOT NULL, kind TEXT NOT NULL, PRIMARY KEY(date,kind))")
    }
}
