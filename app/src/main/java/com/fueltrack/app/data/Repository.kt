package com.fueltrack.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class DbHelper(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "fueltrack.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE fillups(_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "ts INTEGER NOT NULL, odo REAL NOT NULL, liters REAL NOT NULL," +
                "price REAL NOT NULL, cost REAL NOT NULL, fuel TEXT, note TEXT)"
        )
        db.execSQL(
            "CREATE TABLE trips(_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "start_ts INTEGER NOT NULL, end_ts INTEGER NOT NULL, dist REAL NOT NULL," +
                "avg REAL NOT NULL, source TEXT, device TEXT)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS fillups")
        db.execSQL("DROP TABLE IF EXISTS trips")
        onCreate(db)
    }
}

class Repository(ctx: Context) {
    private val helper = DbHelper(ctx)

    fun addFillUp(f: FillUp): Long {
        val v = ContentValues().apply {
            put("ts", f.timestamp)
            put("odo", f.odometerKm)
            put("liters", f.liters)
            put("price", f.pricePerLiter)
            put("cost", f.totalCost)
            put("fuel", f.fuelType)
            put("note", f.note)
        }
        return helper.writableDatabase.insert("fillups", null, v)
    }

    fun deleteFillUp(id: Long) {
        helper.writableDatabase.delete("fillups", "_id=?", arrayOf(id.toString()))
    }

    fun allFillUps(): List<FillUp> {
        val out = mutableListOf<FillUp>()
        helper.readableDatabase.rawQuery("SELECT _id,ts,odo,liters,price,cost,fuel,note FROM fillups ORDER BY ts", null).use { c ->
            while (c.moveToNext()) {
                out += FillUp(
                    id = c.getLong(0),
                    timestamp = c.getLong(1),
                    odometerKm = c.getDouble(2),
                    liters = c.getDouble(3),
                    pricePerLiter = c.getDouble(4),
                    totalCost = c.getDouble(5),
                    fuelType = c.getString(6) ?: "",
                    note = c.getString(7) ?: ""
                )
            }
        }
        return out
    }

    fun addTrip(t: Trip): Long {
        val v = ContentValues().apply {
            put("start_ts", t.startTimestamp)
            put("end_ts", t.endTimestamp)
            put("dist", t.distanceKm)
            put("avg", t.avgSpeedKmh)
            put("source", t.source)
            put("device", t.deviceName)
        }
        return helper.writableDatabase.insert("trips", null, v)
    }

    fun deleteTrip(id: Long) {
        helper.writableDatabase.delete("trips", "_id=?", arrayOf(id.toString()))
    }

    fun allTrips(): List<Trip> {
        val out = mutableListOf<Trip>()
        helper.readableDatabase.rawQuery(
            "SELECT _id,start_ts,end_ts,dist,avg,source,device FROM trips ORDER BY start_ts DESC", null
        ).use { c ->
            while (c.moveToNext()) {
                out += Trip(
                    id = c.getLong(0),
                    startTimestamp = c.getLong(1),
                    endTimestamp = c.getLong(2),
                    distanceKm = c.getDouble(3),
                    avgSpeedKmh = c.getDouble(4),
                    source = c.getString(5) ?: "",
                    deviceName = c.getString(6) ?: ""
                )
            }
        }
        return out
    }

    fun stats(): Stats {
        val fills = allFillUps().sortedBy { it.odometerKm }
        val trips = allTrips()
        val gpsKm = trips.sumOf { it.distanceKm }

        if (fills.size < 2) {
            return Stats(
                fillCount = fills.size,
                tripCount = trips.size,
                totalKm = 0.0,
                gpsKm = gpsKm,
                totalLiters = fills.sumOf { it.liters },
                totalCost = fills.sumOf { it.totalCost }
            )
        }
        val first = fills.first()
        val last = fills.last()
        val totalKm = (last.odometerKm - first.odometerKm).coerceAtLeast(0.0)
        val totalLiters = fills.drop(1).sumOf { it.liters }
        val totalCost = fills.drop(1).sumOf { it.totalCost }
        val l100 = if (totalKm > 0) totalLiters / totalKm * 100 else null
        val ckm = if (totalKm > 0) totalCost / totalKm else null
        return Stats(
            fillCount = fills.size,
            tripCount = trips.size,
            totalKm = totalKm,
            gpsKm = gpsKm,
            totalLiters = totalLiters,
            totalCost = totalCost,
            lPer100Km = l100,
            costPerKm = ckm
        )
    }
}
