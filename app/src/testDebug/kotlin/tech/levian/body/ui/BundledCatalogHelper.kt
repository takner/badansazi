package tech.levian.body.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.time.Clock
import kotlinx.coroutines.runBlocking
import tech.levian.body.contract.AppContainer
import tech.levian.body.contract.CatalogRepository
import tech.levian.body.data.openGym

/**
 * Loads the real bundled catalog & 40 animated WebP media records from core:data assets
 * so screenshot and UI tests exercise the actual shipped animations instead of synthetic drawings.
 */
object BundledCatalogHelper {
    private var cachedCatalog: CatalogRepository? = null

    fun realCatalog(clock: Clock): CatalogRepository {
        cachedCatalog?.let { return it }
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val real = runBlocking { openGym(ctx, clock) }
        return real.catalog.also { cachedCatalog = it }
    }

    fun AppContainer.withRealBundledMedia(clock: Clock): AppContainer {
        val realCat = realCatalog(clock)
        return copy(
            catalog = object : CatalogRepository {
                override fun exercise(id: String) = realCat.exercise(id) ?: catalog.exercise(id)
                override fun media(id: String) = realCat.media(id)
            },
        )
    }
}
