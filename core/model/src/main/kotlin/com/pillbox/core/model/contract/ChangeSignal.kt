package com.pillbox.core.model.contract

import kotlinx.coroutines.flow.Flow

/**
 * 写入信号。
 *
 * 模块在数据变化后发出新的版本号。界面据此重新读取摘要，
 * 避免跨页面缓存可变状态（约定 §3.1「今日页不缓存可变状态」）。
 *
 * 读摘要的接口本身不变；这里只补一个「有没有变过」的信号，
 * 让今日页在药盒、经期或专注写入后刷新到同一份记录。
 */
interface ChangeSignal {

    /**
     * 版本号；每次数据变化后自增。
     *
     * 首次收集时立即发出当前版本，界面据此拿到初始摘要。
     */
    val version: Flow<Int>
}
