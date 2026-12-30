package indexers.app

import indexers.IndexersServable
import io.github.servablekit.Releases
import io.github.servablekit.android.ServableBundle
import io.github.servablekit.android.ServerApp

/** Indexers. */
class IndexersApp : ServerApp() {
    override val bundle =
        ServableBundle(
            port = PORT,
            releases =
                Releases(
                    list = "https://c4entertainment.github.io/Indexers/versions.json",
                    id = "indexers",
                    download = { "https://github.com/c4Entertainment/Indexers/releases/latest/download/indexers.apk" },
                ),
            servables = { given ->
                listOf(
                    IndexersServable.open(
                        given.host.storage(IndexersServable.ID),
                        given.program("rackett"),
                        given.host.log(IndexersServable.ID),
                        AppBrowser(given.context),
                    ).also { servable = it },
                )
            },
        )

    /** The feed as last opened; null before the server was on. */
    @Volatile
    internal var servable: IndexersServable? = null
        private set

    internal companion object {
        const val PORT = 7985
    }
}
