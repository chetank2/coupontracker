package com.example.coupontracker.extraction

import android.content.Context
import org.json.JSONObject

internal data class OriginalCorpusCase(
    val catalogNumber: Int,
    val file: String,
    val sha256: String,
    val stratum: String,
    val oracleKind: String,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val safetyTags: Set<String>,
    val fieldAssertion: String,
    val expectedOutcome: String,
    val allowCouponWrites: Boolean,
    val surfaceCount: Int
)

object OriginalCouponCorpusOracle {
    private const val ASSET = "oracle/original_coupon_corpus.json"

    internal fun load(context: Context): List<OriginalCorpusCase> =
        context.assets.open(ASSET).bufferedReader().use { reader ->
            val root = JSONObject(reader.readText())
            check(root.getInt("schemaVersion") == 1) { "Unsupported original-corpus oracle" }
            root.getJSONArray("cases").let { cases ->
                List(cases.length()) { index ->
                    val row = cases.getJSONObject(index)
                    OriginalCorpusCase(
                        catalogNumber = row.getInt("catalogNumber"),
                        file = row.getString("file"),
                        sha256 = row.getString("sha256"),
                        stratum = row.getString("stratum"),
                        oracleKind = row.getString("oracleKind"),
                        sourceWidth = row.getInt("sourceWidth"),
                        sourceHeight = row.getInt("sourceHeight"),
                        safetyTags = row.getJSONArray("safetyTags").let { tags ->
                            buildSet { repeat(tags.length()) { add(tags.getString(it)) } }
                        },
                        fieldAssertion = row.getString("fieldAssertion"),
                        expectedOutcome = row.getString("expectedOutcome"),
                        allowCouponWrites = row.getBoolean("allowCouponWrites"),
                        surfaceCount = row.getJSONArray("surfaces").length()
                    )
                }
            }
        }

    fun expectedHash(context: Context, fileName: String): String? =
        load(context).singleOrNull { it.file == fileName }?.sha256
}
