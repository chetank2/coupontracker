package com.example.coupontracker.model

import java.io.File

/** Digest names are the entire IPC vocabulary. Installation owns hashing and publication. */
internal object VisionModelFiles {
    private val filename = Regex("[0-9a-f]{64}\\.litertlm")

    fun requireName(name: String) = require(filename.matches(name))

    fun directory(noBackup: File): File = child(noBackup.canonicalFile, "coupon-vision")

    fun model(noBackup: File, name: String): File {
        requireName(name)
        return child(directory(noBackup), name)
    }

    fun cache(noBackup: File, name: String): File {
        requireName(name)
        return child(child(directory(noBackup), "cache"), name.substringBefore('.'))
    }

    private fun child(parent: File, name: String): File =
        File(parent, name).also { require(it.canonicalFile == it) }
}
