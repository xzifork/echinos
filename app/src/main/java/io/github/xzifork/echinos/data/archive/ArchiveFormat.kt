package io.github.xzifork.echinos.data.archive

import io.github.xzifork.echinos.data.ReceiptFiles
import io.github.xzifork.echinos.data.ReceiptValues
import io.github.xzifork.echinos.data.StoredValues

/**
 * The backup archive, `format_version` 2: constants, the in-memory model and how every Room column maps onto it. The
 * format is documented for people in `app/src/main/assets/archive/README.txt`.
 *
 * Once the owner holds one backup the format is frozen: any change of its content or meaning needs a new
 * [CURRENT_VERSION], a frozen reader for every older version and a committed fixture archive. Version 1 had none of
 * [VALUE_KEYS].
 *
 * ```
 * README.txt                     what the file is, every field (plain English)
 * manifest.json                  format id, format_version, exported_at, app version, counts
 * receipts.json                  every receipt and its pages
 * receipts/<uuid>/<n>.<ext>      page n (1-based) of a receipt, the stored file byte for byte (STORED)
 * ```
 * Entries are written in exactly this order, so import can read the archive as a stream.
 */
object ArchiveFormat {
    /** `format` in manifest.json: tells a backup from any other ZIP. */
    const val FORMAT_ID = "echinos-archive"

    /** The `format` of the backups made while the app was called Receipt Vault; import accepts it for good. */
    const val RECEIPT_VAULT_FORMAT_ID = "receipt-vault-archive"

    /** The only version the writer writes; import accepts 1 through this one. */
    const val CURRENT_VERSION = 2

    const val README_ENTRY = "README.txt"
    const val MANIFEST_ENTRY = "manifest.json"
    const val RECEIPTS_ENTRY = "receipts.json"
    const val IMAGES_PREFIX = "receipts/"

    /** Where the README that is copied into every archive lives in the app's assets. */
    const val README_ASSET = "archive/README.txt"

    /** manifest.json is read whole into memory; larger means damaged. */
    const val MANIFEST_MAX_BYTES: Long = 64L * 1024

    /** receipts.json above this (about 60,000 receipts) is refused by import, so the export refuses to write it. */
    const val RECEIPTS_JSON_MAX_BYTES: Long = 64L * 1024 * 1024

    /** All entries an import reads through without using them (README, directories, unknown) together. */
    const val SKIPPED_MAX_BYTES: Long = 16L * 1024 * 1024

    /** Free storage an import always leaves on top of what it writes. */
    const val FREE_SPACE_HEADROOM_BYTES: Long = 100L * 1000 * 1000

    // manifest.json keys.
    const val KEY_FORMAT = "format"
    const val KEY_FORMAT_VERSION = "format_version"
    const val KEY_EXPORTED_AT = "exported_at"
    const val KEY_APP_VERSION_NAME = "app_version_name"
    const val KEY_APP_VERSION_CODE = "app_version_code"
    const val KEY_RECEIPT_COUNT = "receipt_count"
    const val KEY_TRASHED_RECEIPT_COUNT = "trashed_receipt_count"
    const val KEY_PAGE_COUNT = "page_count"
    const val KEY_IMAGE_BYTES = "image_bytes"

    // receipts.json keys.
    const val KEY_RECEIPTS = "receipts"
    const val KEY_UUID = "uuid"
    const val KEY_SOURCE = "source"
    const val KEY_CAPTURED_AT = "captured_at"
    const val KEY_ADDED_AT = "added_at"
    const val KEY_UPDATED_AT = "updated_at"
    const val KEY_DELETED_AT = "deleted_at"
    const val KEY_NOTE = "note"
    const val KEY_MANUAL_MERCHANT = "manual_merchant"
    const val KEY_MANUAL_DATE = "manual_date"
    const val KEY_MANUAL_TOTAL = "manual_total"
    const val KEY_MANUAL_SIGN = "manual_sign"
    const val KEY_MANUAL_CURRENCY = "manual_currency"
    const val KEY_ASSUMED_CURRENCY = "assumed_currency"
    const val KEY_PAGES = "pages"
    const val KEY_PAGE_ID = "id"
    const val KEY_PAGE_FILE = "file"
    const val KEY_PAGE_BYTES = "bytes"
    const val KEY_PAGE_SHA256 = "sha256"

    val MANIFEST_KEYS: List<String> = listOf(
        KEY_FORMAT, KEY_FORMAT_VERSION, KEY_EXPORTED_AT, KEY_APP_VERSION_NAME, KEY_APP_VERSION_CODE,
        KEY_RECEIPT_COUNT, KEY_TRASHED_RECEIPT_COUNT, KEY_PAGE_COUNT, KEY_IMAGE_BYTES,
    )

    /** What the user typed or checked, and the currency the app assumed; since version 2. */
    val VALUE_KEYS: List<String> = listOf(
        KEY_MANUAL_MERCHANT, KEY_MANUAL_DATE, KEY_MANUAL_TOTAL, KEY_MANUAL_SIGN, KEY_MANUAL_CURRENCY, KEY_ASSUMED_CURRENCY,
    )

    /** The keys of a receipt in [version]; each is always present, and no other. */
    fun receiptKeys(version: Int): List<String> = listOf(
        KEY_UUID, KEY_SOURCE, KEY_CAPTURED_AT, KEY_ADDED_AT, KEY_UPDATED_AT, KEY_DELETED_AT, KEY_NOTE, KEY_PAGES,
    ) + if (version >= 2) VALUE_KEYS else emptyList()

    val PAGE_KEYS: List<String> = listOf(KEY_PAGE_ID, KEY_PAGE_FILE, KEY_PAGE_BYTES, KEY_PAGE_SHA256)

    /** `receipts/<uuid>/<position + 1>.<extension>`: the entry of a receipt's page at 0-based [position]. */
    fun pageEntryName(receiptUuid: String, position: Int, extension: String): String =
        "$IMAGES_PREFIX$receiptUuid/${position + 1}.$extension"

    /** True for 64 lowercase hex digits. */
    fun isSha256Hex(value: String): Boolean =
        value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }
}

/** The archive's two JSON files. */
class ArchiveIndex(val manifest: ArchiveManifest, val receipts: List<ArchiveReceipt>)

/** manifest.json. */
data class ArchiveManifest(
    val formatVersion: Int,
    /** When the export started, with the phone's offset then. */
    val exportedAt: TimeCodec.ParsedTime,
    val appVersionName: String,
    val appVersionCode: Long,
    val receiptCount: Int,
    val trashedReceiptCount: Int,
    val pageCount: Int,
    val imageBytes: Long,
) {
    companion object {
        /** The manifest of [receipts], whose totals it states. */
        fun of(
            receipts: List<ArchiveReceipt>,
            exportedAt: TimeCodec.ParsedTime,
            appVersionName: String,
            appVersionCode: Long,
        ) = ArchiveManifest(
            formatVersion = ArchiveFormat.CURRENT_VERSION,
            exportedAt = exportedAt,
            appVersionName = appVersionName,
            appVersionCode = appVersionCode,
            receiptCount = receipts.size,
            trashedReceiptCount = receipts.count { it.deletedAtMillis != null },
            pageCount = receipts.sumOf { it.pages.size },
            imageBytes = receipts.sumOf { r -> r.pages.sumOf { it.bytes } },
        )
    }
}

/**
 * One receipt of receipts.json: every column of its row except the local id and what is found again from the images.
 * Times are exact epoch milliseconds; [capturedOffsetMinutes] is `captured_utc_offset_min`.
 */
data class ArchiveReceipt(
    val uuid: String,
    val source: String,
    val capturedAtMillis: Long,
    val capturedOffsetMinutes: Int,
    val addedAtMillis: Long,
    val updatedAtMillis: Long,
    val deletedAtMillis: Long?,
    val note: String?,
    /** Only what the user typed or checked, and the assumed currency ([exportedValues]). */
    val values: ReceiptValues,
    /** In page order (`page_index`). */
    val pages: List<ArchivePage>,
)

/**
 * What the archive holds of [values], each in its stored form, so an export never writes a value that import refuses: a
 * shop name is repaired, any other value that has no stored form is left out.
 */
fun exportedValues(values: ReceiptValues) = ReceiptValues(
    manualMerchant = values.manualMerchant?.let(StoredValues::merchant),
    manualDate = values.manualDate?.takeIf(::isDateOrEmpty),
    manualTotal = values.manualTotal?.takeIf(::isAmountOrEmpty),
    manualSign = values.manualSign?.takeIf(StoredValues::isSign),
    manualCurrency = values.manualCurrency?.takeIf(StoredValues::isCurrency),
    assumedCurrency = values.assumedCurrency?.takeIf(StoredValues::isCurrency),
)

private fun isDateOrEmpty(text: String) = text.isEmpty() || StoredValues.date(text) != null

private fun isAmountOrEmpty(text: String) = text.isEmpty() || StoredValues.isAmount(text)

/**
 * One page: [id] is the random UUID part of its stored file name (its stable identity together with the receipt's
 * uuid), [extension] the rest. [bytes] and [sha256] describe the file; SHA-256 is never an identity.
 */
data class ArchivePage(
    val id: String,
    val extension: String,
    val bytes: Long,
    val sha256: String,
) {
    /** The page row's `file_name`, `<id>.<extension>`. */
    val fileName: String get() = "$id.$extension"

    init {
        require(extension in ReceiptFiles.KNOWN_EXTENSIONS) { "Unknown extension $extension" }
    }
}
