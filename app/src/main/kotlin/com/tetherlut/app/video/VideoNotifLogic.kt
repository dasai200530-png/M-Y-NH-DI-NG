package com.tetherlut.app.video

object VideoNotifLogic {
    fun percent(p: VideoProgress): Int = when (p) {
        is VideoProgress.Preparing -> if (p.total <= 0) 0 else (30f * p.done / p.total).toInt()
        is VideoProgress.Encoding -> p.fraction.coerceIn(0f, 1f).let { f -> if (p.wholeJob) 95f * f else 30f + 65f * f }.toInt()
        VideoProgress.Saving -> 95
    }

    fun text(p: VideoProgress): String = when (p) {
        is VideoProgress.Preparing -> "Đang chuẩn bị ảnh ${p.done}/${p.total}"
        is VideoProgress.Encoding -> "Đang dựng video ${percent(p)}%"
        VideoProgress.Saving -> "Đang lưu vào thư viện…"
    }

    fun shouldPost(lastAtMs: Long, nowMs: Long, lastPct: Int, pct: Int): Boolean =
        pct != lastPct && nowMs - lastAtMs >= 500
}
