package com.fueltrack.app.bt

/**
 * OBD 适配器的"唯一占用者"令牌（v2.6）。
 *
 * BLE / 经典串口一次只允许一个客户端。行程记录服务和诊断页如果同时连同一个适配器，
 * 就会互相把对方踢下线 —— 用户看到的就是「一会儿连上、一会儿断开」。
 * 这里用进程级令牌保证同一时刻只有一个模块在使用适配器。
 */
object ObdLease {

    private var owner: String? = null

    /** 申请占用；同一模块可重入。 */
    @Synchronized
    fun acquire(tag: String): Boolean {
        val cur = owner
        if (cur == null || cur == tag) {
            owner = tag
            return true
        }
        return false
    }

    @Synchronized
    fun release(tag: String) {
        if (owner == tag) owner = null
    }

    @Synchronized
    fun current(): String? = owner
}
