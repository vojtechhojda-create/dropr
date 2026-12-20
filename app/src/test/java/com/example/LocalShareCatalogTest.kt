package com.example

import com.example.core.transfer.LocalCatalogEntry
import com.example.core.transfer.LocalCatalogFilter
import com.example.core.transfer.LocalCatalogSource
import com.example.core.transfer.LocalShareCatalog
import com.example.core.transfer.ShareItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalShareCatalogTest {

    private fun entry(
        key: String,
        name: String,
        mime: String,
        source: LocalCatalogSource = LocalCatalogSource.RECEIVED,
        modifiedMs: Long = 1_000L,
    ): LocalCatalogEntry = LocalCatalogEntry(
        key = key,
        item = ShareItem(
            displayName = name,
            mimeType = mime,
            sizeBytes = 1024L,
        ),
        source = source,
        lastModifiedMs = modifiedMs,
        isImage = LocalShareCatalog.isImageMimeOrName(mime, name),
    )

    @Test
    fun isImageMimeOrName_detectsImagesByMimeAndExtension() {
        assertTrue(LocalShareCatalog.isImageMimeOrName("image/png", "photo.bin"))
        assertTrue(LocalShareCatalog.isImageMimeOrName("application/octet-stream", "vacation.HEIC"))
        assertTrue(LocalShareCatalog.isImageMimeOrName("application/octet-stream", "clip.webp"))
        assertFalse(LocalShareCatalog.isImageMimeOrName("application/pdf", "report.pdf"))
        assertFalse(LocalShareCatalog.isImageMimeOrName("video/mp4", "movie.mp4"))
    }

    @Test
    fun filterEntries_filtersByCategoryAndQuery() {
        val items = listOf(
            entry("1", "sunset.jpg", "image/jpeg"),
            entry("2", "invoice.pdf", "application/pdf"),
            entry("3", "sunset_copy.png", "image/png"),
            entry("4", "archive.zip", "application/zip"),
        )

        val images = LocalShareCatalog.filterEntries(items, LocalCatalogFilter.IMAGES, "")
        assertEquals(listOf("1", "3"), images.map { it.key })

        val files = LocalShareCatalog.filterEntries(items, LocalCatalogFilter.FILES, "")
        assertEquals(listOf("2", "4"), files.map { it.key })

        val searched = LocalShareCatalog.filterEntries(items, LocalCatalogFilter.IMAGES, "COPY")
        assertEquals(listOf("3"), searched.map { it.key })

        val allSearch = LocalShareCatalog.filterEntries(items, LocalCatalogFilter.ALL, "invoice")
        assertEquals(listOf("2"), allSearch.map { it.key })
    }

    @Test
    fun mergeAndSort_deduplicatesByHighestPriorityAndSortsNewestFirst() {
        val merged = LocalShareCatalog.mergeAndSort(
            listOf(
                entry("dup", "photo.jpg", "image/jpeg", LocalCatalogSource.OWNED_MEDIA, modifiedMs = 100L),
                entry("dup", "photo.jpg", "image/jpeg", LocalCatalogSource.RECENT, modifiedMs = 500L),
                entry("old", "notes.txt", "text/plain", LocalCatalogSource.RECEIVED, modifiedMs = 200L),
                entry("new", "deck.pdf", "application/pdf", LocalCatalogSource.SAVED_FOLDER, modifiedMs = 900L),
            )
        )

        assertEquals(listOf("new", "dup", "old"), merged.map { it.key })
        assertEquals(LocalCatalogSource.RECENT, merged.first { it.key == "dup" }.source)
    }
}
