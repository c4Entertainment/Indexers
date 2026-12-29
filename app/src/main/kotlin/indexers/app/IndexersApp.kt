package indexers.app

import indexers.IndexersServable
import io.github.servablekit.android.ServableBundle
import io.github.servablekit.android.ServerApp

/** Indexers. */
class IndexersApp : ServerApp() {
    override val bundle =
        ServableBundle(
            port = PORT,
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
