package com.fueltrack.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class DbHelper(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "fueltrack.db", null, 5) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE fillups(_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "ts INTEGER NOT NULL, odo REAL NOT NULL, liters REAL NOT NULL," +
                "price REAL NOT NULL, cost REAL NOT NULL, fuel TEXT, note TEXT," +
                "source TEXT, level_pct REAL)"
        )
        db.execSQL(
            "CREATE TABLE trips(_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "start_ts INTEGER NOT NULL, end_ts INTEGER NOT NULL, dist REAL NOT NULL," +
                "avg REAL NOT NULL, source TEXT, device TEXT," +
                "start_fuel REAL, end_fuel REAL, fuel_liters REAL, fuel_l100 REAL," +
                "route TEXT)"
        )
        createFuelBands(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE trips ADD COLUMN start_fuel REAL")
            db.execSQL("ALTER TABLE trips ADD COLUMN end_fuel REAL")
            db.execSQL("ALTER TABLE trips ADD COLUMN fuel_liters REAL")
            db.execSQL("ALTER TABLE trips ADD COLUMN fuel_l100 REAL")
        }
        if (oldVersion < 3) {
            createFuelBands(db)
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE fillups ADD COLUMN source TEXT")
            db.execSQL("ALTER TABLE fillups ADD COLUMN level_pct REAL")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE trips ADD COLUMN route TEXT")
        }
    }

    /** v1.8：按车速分档累计的 OBD 油耗。 */
    private fun createFuelBands(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS fuel_bands(band TEXT PRIMARY KEY," +
                " dist REAL NOT NULL, liters REAL NOT NULL, seconds INTEGER NOT NULL)"
        )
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
            put("source", f.source.name)
            if (f.levelPct == null) putNull("level_pct") else put("level_pct", f.levelPct)
        }
        return helper.writableDatabase.insert("fillups", null, v)
    }

    /** v2.0：补填/修改一条已存在的记录（OBD 记录的单价、升数都可以后补）。 */
    fun updateFillUp(id: Long, odometerKm: Double, liters: Double, pricePerLiter: Double, fuelType: String, note: String) {
        val v = ContentValues().apply {
            put("odo", odometerKm)
            put("liters", liters)
            put("price", pricePerLiter)
            put("cost", liters * pricePerLiter)
            put("fuel", fuelType)
            put("note", note)
        }
        helper.writableDatabase.update("fillups", v, "_id=?", arrayOf(id.toString()))
    }

    fun deleteFillUp(id: Long) {
        helper.writableDatabase.delete("fillups", "_id=?", arrayOf(id.toString()))
    }

    fun allFillUps(): List<FillUp> {
        val out = mutableListOf<FillUp>()
        helper.readableDatabase.rawQuery(
            "SELECT _id,ts,odo,liters,price,cost,fuel,note,source,level_pct FROM fillups ORDER BY ts", null
        ).use { c ->
            while (c.moveToNext()) {
                out += FillUp(
                    id = c.getLong(0),
                    timestamp = c.getLong(1),
                    odometerKm = c.getDouble(2),
                    liters = c.getDouble(3),
                    pricePerLiter = c.getDouble(4),
                    totalCost = c.getDouble(5),
                    fuelType = c.getString(6) ?: "",
                    note = c.getString(7) ?: "",
                    source = runCatching { FillSource.valueOf(c.getString(8) ?: "") }
                        .getOrDefault(FillSource.MANUAL),
                    levelPct = if (c.isNull(9)) null else c.getDouble(9)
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
            if (t.startFuelLevelPct == null) putNull("start_fuel") else put("start_fuel", t.startFuelLevelPct)
            if (t.endFuelLevelPct == null) putNull("end_fuel") else put("end_fuel", t.endFuelLevelPct)
            if (t.estimatedFuelLiters == null) putNull("fuel_liters") else put("fuel_liters", t.estimatedFuelLiters)
            if (t.estimatedLPer100Km == null) putNull("fuel_l100") else put("fuel_l100", t.estimatedLPer100Km)
            put("route", if (t.route.isEmpty()) null else RouteCodec.encode(t.route))
        }
        return helper.writableDatabase.insert("trips", null, v)
    }

    fun deleteTrip(id: Long) {
        helper.writableDatabase.delete("trips", "_id=?", arrayOf(id.toString()))
    }

    fun allTrips(): List<Trip> {
        val out = mutableListOf<Trip>()
        helper.readableDatabase.rawQuery(
            "SELECT _id,start_ts,end_ts,dist,avg,source,device,start_fuel,end_fuel,fuel_liters,fuel_l100,route " +
                "FROM trips ORDER BY start_ts DESC", null
        ).use { c ->
            while (c.moveToNext()) {
                out += Trip(
                    id = c.getLong(0),
                    startTimestamp = c.getLong(1),
                    endTimestamp = c.getLong(2),
                    distanceKm = c.getDouble(3),
                    avgSpeedKmh = c.getDouble(4),
                    source = c.getString(5) ?: "",
                    deviceName = c.getString(6) ?: "",
                    route = RouteCodec.decode(if (c.isNull(11)) null else c.getString(11)),
                    startFuelLevelPct = if (c.isNull(7)) null else c.getDouble(7),
                    endFuelLevelPct = if (c.isNull(8)) null else c.getDouble(8),
                    estimatedFuelLiters = if (c.isNull(9)) null else c.getDouble(9),
                    estimatedLPer100Km = if (c.isNull(10)) null else c.getDouble(10)
                )
            }
        }
        return out
    }

    fun stats(): Stats {
        // v2.0：OBD 记录没有表显里程（odo=0），不参与「表显里程差」统计
        val fills = allFillUps().filter { it.odometerKm > 0.0 }.sortedBy { it.odometerKm }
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

    // ---------- v1.8：OBD 分段油耗累计 ----------

    /** 把一次行程的分档数据累加进库里（每档一行）。 */
    fun addBandStats(stats: List<BandStat>) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            stats.forEach { s ->
                if (s.distanceKm <= 0.0 && s.liters <= 0.0 && s.seconds <= 0L) return@forEach
                val updated = db.compileStatement(
                    "UPDATE fuel_bands SET dist = dist + ?, liters = liters + ?, seconds = seconds + ? WHERE band = ?"
                ).use { st ->
                    st.bindDouble(1, s.distanceKm)
                    st.bindDouble(2, s.liters)
                    st.bindLong(3, s.seconds)
                    st.bindString(4, s.band.name)
                    st.executeUpdateDelete()
                }
                if (updated == 0) {
                    val v = ContentValues().apply {
                        put("band", s.band.name)
                        put("dist", s.distanceKm)
                        put("liters", s.liters)
                        put("seconds", s.seconds)
                    }
                    db.insert("fuel_bands", null, v)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun bandStats(): List<BandStat> {
        val out = mutableMapOf<SpeedBand, BandStat>()
        helper.readableDatabase.rawQuery(
            "SELECT band, dist, liters, seconds FROM fuel_bands", null
        ).use { c ->
            while (c.moveToNext()) {
                val band = runCatching { SpeedBand.valueOf(c.getString(0)) }.getOrNull() ?: continue
                out[band] = BandStat(
                    band = band,
                    distanceKm = c.getDouble(1),
                    liters = c.getDouble(2),
                    seconds = c.getLong(3)
                )
            }
        }
        return SpeedBand.entries.map { band -> out[band] ?: BandStat(band) }
    }

    fun clearBandStats() {
        helper.writableDatabase.delete("fuel_bands", null, null)
    }
}
