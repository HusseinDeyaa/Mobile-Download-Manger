package acr.browser.lightning.html.homepage

import acr.browser.lightning.concurrency.CoroutineDispatchers
import acr.browser.lightning.constant.FILE
import acr.browser.lightning.di.GeneratedHtmlDir
import acr.browser.lightning.html.HtmlPageFactory
import acr.browser.lightning.search.SearchEngineProvider
import acr.browser.lightning.theme.ThemeProvider
import acr.browser.lightning.utils.ThreadSafeFileProvider
import android.app.Application
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileWriter
import javax.inject.Inject

class HomePageFactory @Inject constructor(
    @Suppress("unused") private val application: Application,
    @Suppress("unused") private val searchEngineProvider: SearchEngineProvider,
    @Suppress("unused") private val homePageReader: HomePageReader,
    @Suppress("unused") private val themeProvider: ThemeProvider,
    private val coroutineDispatchers: CoroutineDispatchers,
    @GeneratedHtmlDir private val generatedHtmlDir: ThreadSafeFileProvider,
) : HtmlPageFactory {

    override suspend fun buildPage(): String = withContext(coroutineDispatchers.io) {
        val page = createHomePage()
        FileWriter(page, false).use {
            it.write("<!DOCTYPE html><html><body></body></html>")
        }

        "$FILE$page"
    }

    private suspend fun createHomePage(): File {
        val generatedHtml = generatedHtmlDir.file()
        generatedHtml.mkdirs()
        return File(generatedHtml, FILENAME)
    }

    companion object {
        const val FILENAME = "homepage.html"
    }
}