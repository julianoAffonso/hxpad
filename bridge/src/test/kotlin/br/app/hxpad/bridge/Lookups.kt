package br.app.hxpad.bridge

import java.net.InetAddress
import java.net.spi.InetAddressResolver
import java.net.spi.InetAddressResolverProvider
import java.util.concurrent.CopyOnWriteArrayList
import java.util.stream.Stream

/** Writes down each name (and address) these tests' Java looks up, and answers as the system does. Java finds it by META-INF/services. */
class Lookups : InetAddressResolverProvider() {
    override fun name() = "written down"

    override fun get(configuration: Configuration): InetAddressResolver {
        val system = configuration.builtinResolver()
        return object : InetAddressResolver {
            override fun lookupByName(host: String, policy: InetAddressResolver.LookupPolicy): Stream<InetAddress> { asked += host; return system.lookupByName(host, policy) }
            override fun lookupByAddress(address: ByteArray): String { asked += address.joinToString("."); return system.lookupByAddress(address) }
        }
    }

    companion object { val asked = CopyOnWriteArrayList<String>() }
}
