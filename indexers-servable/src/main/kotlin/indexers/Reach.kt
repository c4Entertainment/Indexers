package indexers

import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * **Who the feed answers**: the programs on this device alone, or everything on its network that has the key.
 *
 * On a network the engine's download links, which are on its own loopback, are given as this feed's ([links]) at the
 * address it was asked at.
 */
enum class Reach {
    DEVICE,
    NETWORK,
    ;

    companion object {
        /** Under [IndexersServable.PATH]'s parent, the download link of one release. */
        const val DOWNLOAD = "/torznab/dl"

        private val ENGINE = Regex("http://127\\.0\\.0\\.1:\\d+/dl/([A-Za-z0-9._~%-]+)\\?apikey=[^\"<&\\s]*")
        private val HOST = Regex("[A-Za-z0-9.-]+(:\\d{1,5})?|\\[[0-9A-Fa-f:.]+](:\\d{1,5})?")

        /** [feed] with its download links at [host], opened with [key]; null where [host] is no address. */
        fun links(
            feed: String,
            host: String,
            key: String,
        ): String? = if (HOST.matches(host)) ENGINE.replace(feed) { "http://$host$DOWNLOAD/${it.groupValues[1]}?apikey=$key" } else null

        /** This device's address on its network, the one it reaches the internet from; null without one. Nothing is sent. */
        fun address(): String? =
            runCatching {
                DatagramSocket().use {
                    it.connect(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1)), 53))
                    it.localAddress.takeIf { own -> own is Inet4Address && own.isSiteLocalAddress }?.hostAddress
                }
            }.getOrNull()
    }
}
