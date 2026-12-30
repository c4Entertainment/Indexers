package indexers.computer

import indexers.IndexersServable
import indexers.Reach
import io.github.servablekit.Releases
import io.github.servablekit.Servable
import io.github.servablekit.jvm.Bundle
import io.github.servablekit.jvm.runServer
import java.io.File

/** Indexers on a computer: its feed answers the computer's network. The engine is the program `INDEXERS_ENGINE` names. */
object Indexers : Bundle {
    override val name = "Indexers"
    override val version: String = Indexers::class.java.`package`?.implementationVersion ?: "dev"
    override val releases =
        Releases(
            list = "https://c4entertainment.github.io/Indexers/versions.json",
            id = "indexers",
            command = "curl -fsSL https://github.com/c4Entertainment/Indexers/releases/latest/download/install.sh | sh",
        )

    override fun open(given: Bundle.Given): List<Servable> =
        listOf(
            IndexersServable.open(
                given.host.storage(IndexersServable.ID),
                File(System.getenv("INDEXERS_ENGINE") ?: error("Set INDEXERS_ENGINE to the search engine's program.")),
                given.host.log(IndexersServable.ID),
                reach = Reach.NETWORK,
            ),
        )
}

fun main(args: Array<String>) = runServer(Indexers, args)
