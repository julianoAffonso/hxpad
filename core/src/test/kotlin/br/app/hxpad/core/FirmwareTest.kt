package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class FirmwareTest {
    private val stockUnit = Firmware.of(null, extras = false)
    private val untold = Firmware.of(null, extras = true)
    private fun told(vararg features: String, nam: Int = 0) = Firmware.of(BuildInfo(1, features.toList(), nam, emptyMap()), extras = true)

    private fun knob(id: String, type: String = "float") = ModelList.Knob(id, id, type)
    private fun model(symbol: String, cost: Int, vararg knobs: ModelList.Knob, category: String = "dynamics") = ModelList.Model(symbol, symbol, category, cost, knobs.toList())

    /** Line 6's catalog and HXtra's, in small: a gate with a knob added, a loop with three, a fuzz the capture player replaces, an amp only its cost differs for. */
    private val stock = ModelList(mapOf(
        1 to model("Gate", 100, knob("Threshold"), knob("Decay")),
        2 to model("Loop", 50, knob("Send"), knob("Return"), category = "fxloop"),
        3 to model("Fuzz", 300, knob("Gain"), knob("Clipping", "int")),
        4 to model("Amp", 2000, knob("Drive")),
    ))
    private val hxtra = ModelList(mapOf(
        1 to model("Gate", 120, knob("Threshold"), knob("Decay"), knob("InputSidechain", "bool")),
        2 to model("Loop", 60, knob("Send"), knob("Return"), knob("NoiseGate", "bool"), knob("GateThreshold"), knob("GateDecay"), category = "fxloop"),
        3 to model("NAMLite", 900, knob("Drive"), knob("Polarity", "int")),
        4 to model("Amp", 2100, knob("Drive")),
    ))

    private fun ids(l: ModelList, id: Int) = l[id]!!.knobs.map { it.id }

    @Test fun neitherAnswerIsLine6sFirmware() {
        assertEquals(Firmware.Kind.STOCK, stockUnit.kind)
        assertEquals(Firmware.Kind.HXTRA_UNTOLD, untold.kind)
        assertEquals(Firmware.Kind.HXTRA, told().kind)
        // build info decides even if the extras were refused
        assertEquals(Firmware.Kind.HXTRA, Firmware.of(BuildInfo(1, emptyList(), 0, emptyMap()), extras = false).kind)
        // a build from before the extras that answers for a setting of its own is a customised one too
        assertEquals(Firmware.Kind.HXTRA_UNTOLD, Firmware.of(null, extras = false, ownSetting = true).kind)
        assertFalse(stockUnit.has(Firmware.MORE_BLOCKS)); assertFalse(stockUnit.nam)
        assertTrue(untold.has(Firmware.MORE_BLOCKS)); assertTrue(untold.nam)
        assertFalse(told(Firmware.FX_GATE).has(Firmware.MORE_BLOCKS)); assertFalse(told(Firmware.FX_GATE).nam)
        assertTrue(told(nam = 2).nam)
    }

    @Test fun aStockUnitGetsLine6sCatalogWhole() {
        assertEquals(stock.models, stock.on(stockUnit, hxtra).models)
    }

    @Test fun anHxtraBuildThatDoesNotTellGetsHxtrasCatalogWhole() {
        // but for the costs: a build that cannot say it counts by HXtra's measured ones counts by Line 6's
        val got = stock.on(untold, hxtra)
        assertEquals(hxtra.models.mapValues { (id, m) -> m.copy(cost = stock[id]?.takeIf { it.symbol == m.symbol }?.cost ?: m.cost) }, got.models)
        assertEquals(2000, got[4]!!.cost)
    }

    @Test fun theDspLimitIsLine6sUnlessTheBuildSaysItCountsByMeasuredCosts() {
        assertEquals(9000, stockUnit.dspLimit)
        assertEquals(9000, untold.dspLimit)
        assertEquals(9000, told(Firmware.MORE_BLOCKS).dspLimit)
        assertEquals(9500, told(Firmware.REAL_COSTS).dspLimit)
    }

    @Test fun aBuildThatTellsGetsEachFeatureByItsName() {
        val gateOnly = stock.on(told(Firmware.GATE_SIDECHAIN), hxtra)
        assertEquals(listOf("Threshold", "Decay", "InputSidechain"), ids(gateOnly, 1))
        assertEquals(listOf("Send", "Return"), ids(gateOnly, 2))
        assertEquals("Fuzz", gateOnly[3]!!.symbol)
        assertEquals(2000, gateOnly[4]!!.cost)

        val loopsCostsNam = stock.on(told(Firmware.FX_GATE, Firmware.REAL_COSTS, nam = 1), hxtra)
        assertEquals(listOf("Threshold", "Decay"), ids(loopsCostsNam, 1))
        assertEquals(listOf("Send", "Return", "NoiseGate", "GateThreshold", "GateDecay"), ids(loopsCostsNam, 2))
        assertEquals("NAMLite", loopsCostsNam[3]!!.symbol)
        assertEquals(listOf("Drive", "Polarity"), ids(loopsCostsNam, 3))
        assertEquals(2100, loopsCostsNam[4]!!.cost)
        assertEquals(120, loopsCostsNam[1]!!.cost)

        // a build with nothing of the catalog's is Line 6's catalog
        assertEquals(stock.models, stock.on(told("splash"), hxtra).models)
    }

    /** No firmware gets a knob it does not have: the list is Line 6's, or Line 6's with the added knobs of features it named. */
    @Test fun noKnobBeyondWhatTheUnitHas() {
        val firmwares = listOf(stockUnit, told(), told(Firmware.GATE_SIDECHAIN), told(Firmware.FX_GATE), told(Firmware.GATE_SIDECHAIN, Firmware.FX_GATE, nam = 2))
        for (f in firmwares) for ((id, s) in stock.models) {
            val got = stock.on(f, hxtra)[id]!!
            if (got.symbol != s.symbol) { assertTrue(f.nam); continue }
            assertEquals("Line 6's knobs lead, in place", s.knobs, got.knobs.take(s.knobs.size))
            for (k in got.knobs.drop(s.knobs.size)) assertTrue("${k.id} on $f", f.has(Firmware.ADDED_KNOBS.getValue(k.id)))
        }
    }

    @Test fun anAddedKnobTheAppCannotPlaceEndsTheList() {
        val f = told(Firmware.FX_GATE, Firmware.GATE_SIDECHAIN)
        // a knob no feature is known for: nothing after Line 6's is taken from there on
        assertEquals(listOf("A"), Firmware.knobs(listOf("A"), listOf("A", "Mystery", "NoiseGate"), { it }, f))
        // a list that does not start with Line 6's: Line 6's
        assertEquals(listOf("A", "B"), Firmware.knobs(listOf("A", "B"), listOf("B", "A", "NoiseGate"), { it }, f))
        // the first added knob's feature is absent: the later one would sit at another index, so it is not taken
        assertEquals(listOf("A"), Firmware.knobs(listOf("A"), listOf("A", "InputSidechain", "NoiseGate"), { it }, told(Firmware.FX_GATE)))
        assertFalse(Firmware.handled("M", listOf("A"), "M", listOf("A", "Mystery")))
        assertFalse(Firmware.handled("M", listOf("A", "B"), "M", listOf("B", "A")))
        assertFalse(Firmware.handled("M", listOf("A"), "Other", listOf("A")))
        assertTrue(Firmware.handled("M", listOf("A"), "M", listOf("A", "NoiseGate")))
        assertTrue(Firmware.handled("Fuzz", listOf("A"), "HD2_DistNAMLite", listOf("B")))
    }

    @Test fun theValuesAUnitKeepsForAModel() {
        assertEquals(3, Firmware.values("distortion", listOf("a", "b", "c"), 1))
        assertEquals(4, Firmware.values("delay", listOf("a", "b", "c"), 8))            // and its trails
        assertEquals(3, Firmware.values("delay", listOf("a", "b", "DryThru"), 8))
        assertEquals(4, Firmware.values("fxloop", listOf("Send", "Return", "Mix"), 9))
        assertEquals(6, Firmware.values("cab", listOf("a", "b", "c", "d", "e"), 15))    // and its microphone
        assertEquals(7, Firmware.values("cab_ir_interp", listOf("1", "2", "3", "4", "5", "6", "7", "IrData"), 31))
        assertEquals(4, Firmware.values("looper", List(10) { "$it" }, 22))
        assertEquals(3, Firmware.values("amp", listOf("a", "b", "c"), 18))
    }

    @Test fun aBlockOfAnotherCountOrTypeIsNotTheCatalogsModel() {
        val loop = stock[2]!!
        fun agrees(m: ModelList.Model, sent: List<Mp>) = Firmware.agrees(m.category, m.knobs.map { it.id }, m.knobs.map { it.type }, 9, sent)
        val three = listOf(Mp.F32(0f), Mp.F32(0f), Mp.Bool(true))                              // Send, Return, trails
        val six = listOf(Mp.F32(0f), Mp.F32(0f), Mp.Bool(false), Mp.F32(0f), Mp.F32(0f), Mp.Bool(true))
        assertTrue(agrees(loop, three)); assertFalse(agrees(loop, six))
        assertTrue(agrees(hxtra[2]!!, six)); assertFalse(agrees(hxtra[2]!!, three))
        // as many values, another type at a knob's place
        assertFalse(Firmware.agrees("distortion", listOf("Gain", "Clipping"), listOf("float", "int"), 1, listOf(Mp.F32(0f), Mp.F32(1f))))
        assertFalse(stock.agrees(99, 1, emptyList()))
    }

    /** A build with knobs the app has no catalog of: the model's own values are still the first, and keep their names. */
    @Test fun aBlockThatGoesOnAfterItsModelKeepsTheModelsNames() {
        fun added(category: String, symbol: String, knobs: List<String>, types: List<String>, kind: Int, sent: List<Mp>, second: Boolean = false) =
            Firmware.added(category, symbol, knobs, types, kind, sent, second)
        val gain = listOf("Gain", "Tone"); val ff = listOf("float", "float")
        // a distortion with three knobs more (HXtra's Distortion Mix): float, int, float
        assertEquals(3, added("distortion", "HD2_DistX", gain, ff, 1, listOf(Mp.F32(0f), Mp.F32(0f), Mp.F32(300f), Mp.Int(1), Mp.F32(.5f))))
        assertEquals("the model as it is has nothing added", 0, added("distortion", "HD2_DistX", gain, ff, 1, listOf(Mp.F32(0f), Mp.F32(0f))))
        assertEquals("another type where a knob of the model is: not this model", 0, added("distortion", "HD2_DistX", gain, ff, 1, listOf(Mp.F32(0f), Mp.Int(0), Mp.F32(0f))))
        // a delay keeps its trails last, after what was added
        assertEquals(1, added("delay", "HD2_DelayX", gain, ff, 8, listOf(Mp.F32(0f), Mp.F32(0f), Mp.F32(1f), Mp.Bool(true))))
        assertEquals("its own count, with the trails", 0, added("delay", "HD2_DelayX", gain, ff, 8, listOf(Mp.F32(0f), Mp.F32(0f), Mp.Bool(true))))
        assertEquals("no trails at the end: not known", 0, added("delay", "HD2_DelayX", gain, ff, 8, listOf(Mp.F32(0f), Mp.F32(0f), Mp.F32(1f), Mp.F32(1f))))
        assertEquals("the second half of a pair has no trails", 1, added("delay", "HD2_DelayX", gain, ff, 8, listOf(Mp.F32(0f), Mp.F32(0f), Mp.F32(1f)), second = true))
        // where the count is not the catalog's, or the last parameter is hidden, nothing is said
        val more = listOf(Mp.F32(0f), Mp.F32(0f), Mp.F32(0f), Mp.F32(0f))
        assertEquals(0, added("cab", "HD2_CabX", gain, ff, 15, more))
        assertEquals(0, added("looper", "HD2_Looper", gain, ff, 22, more))
        assertEquals(0, added("distortion", "HD2_DistLine6BronzeMaster", gain, ff, 1, more))
        assertEquals(0, added("delay", "HD2_DelayX", listOf("Gain", "DryThru"), listOf("float", "bool"), 8, listOf(Mp.F32(0f), Mp.Bool(true), Mp.F32(0f), Mp.Bool(true))))
        assertEquals(2, added("distortion", "HD2_DistX", gain, ff, 1, more))
    }

    /** Bronze Master ends in a parameter the unit hides, and a build's knobs go before it. */
    @Test fun knobsPutBeforeAHiddenLastOneArePlacedThere() {
        val stock = listOf("Drive", "Level", "Smart")
        assertEquals(3, Firmware.placed(stock, stock + listOf("Frequency", "Mode")))
        assertEquals(2, Firmware.placed(stock, listOf("Drive", "Level", "Frequency", "Mode", "Mix", "Smart")))
        assertNull(Firmware.placed(stock, listOf("Drive", "Frequency", "Level", "Smart")))
        assertNull(Firmware.placed(stock, listOf("Drive", "Level")))
        val full = listOf("Drive", "Level", "Frequency", "Mode", "Mix", "Smart"); val f = List(6) { "float" }
        val told = Firmware(Firmware.Kind.HXTRA, setOf(Firmware.DIST_XOVER))
        assertEquals(full, Firmware.knobs(stock, full, { it }, told))
        assertEquals("a build without the feature has Line 6's", stock, Firmware.knobs(stock, full, { it }, Firmware(Firmware.Kind.HXTRA, emptySet())))
        // a preset saved with them, opened for a unit without: the three in the middle go
        assertEquals(2..4, Firmware.extra("distortion", stock, f.take(3), full, f, 1, List(6) { Mp.F32(0f) }))
    }

    /** A preset saved with another build's knobs loses those values and no other: the trails stay last. */
    @Test fun theValuesOfKnobsTheUnitLacksAreFound() {
        val a = stock[2]!!; val b = hxtra[2]!!
        fun extra(from: ModelList.Model, full: ModelList.Model, kind: Int, sent: List<Mp>) = Firmware.extra(from.category, from.knobs.map { it.id }, from.knobs.map { it.type }, full.knobs.map { it.id }, full.knobs.map { it.type }, kind, sent)
        val three = listOf(Mp.F32(0f), Mp.F32(0f), Mp.Bool(true))
        val six = listOf(Mp.F32(0f), Mp.F32(0f), Mp.Bool(false), Mp.F32(0f), Mp.F32(0f), Mp.Bool(true))
        assertEquals(2..4, extra(a, b, 9, six))
        assertEquals(three, six.filterIndexed { i, _ -> i !in 2..4 })
        assertNull("the unit's own block stays", extra(a, b, 9, three))
        assertNull("a unit with the knobs keeps them", extra(b, b, 9, six))
        assertNull("a block of neither is left alone", extra(a, b, 9, six.dropLast(1)))
        val f = stock[1]!!; val g = hxtra[1]!!
        assertEquals(2..2, extra(f, g, 1, listOf(Mp.F32(0f), Mp.F32(0f), Mp.Bool(true))))
    }

    @Test fun theVersionIsReadAsTheUnitShowsIt() {
        assertEquals("3.80.0", Firmware(Firmware.Kind.STOCK, version = 0x03800000).versionText)
        assertEquals("3.71.0", Firmware(Firmware.Kind.STOCK, version = 0x03710000).versionText)
        assertEquals("", stockUnit.versionText)
        assertTrue(Firmware(Firmware.Kind.STOCK, version = 0x03800000, device = "P33").known)
        assertFalse(Firmware(Firmware.Kind.STOCK, version = 0x03820000, device = "P33").known)
        assertFalse(Firmware(Firmware.Kind.STOCK, version = 0x03800000, device = "P34").known)
        assertFalse(stockUnit.known)
        assertNull(stockUnit.version)
    }

    /** The two catalogs the app ships: every model they disagree on is one the rule knows what to do with. */
    @Test fun everyDifferenceOfTheShippedCatalogsIsHandled() {
        val dir = File("../app/src/main/assets")
        assumeTrue(File(dir, "catalog-stock.json").exists() && File(dir, "catalog.json").exists())
        val s = ModelList.parse(File(dir, "catalog-stock.json").readText())
        val h = ModelList.parse(File(dir, "catalog.json").readText())
        assertEquals("Line 6's model numbers, all in HXtra's", emptySet<Int>(), s.models.keys - h.models.keys)
        // what only HXtra's has is a block the rule knows by its feature
        for (id in h.models.keys - s.models.keys) {
            val own = Firmware.OWN_BLOCKS.single { it.id == id }
            assertEquals(own.symbol, h[id]!!.symbol); assertEquals(own.name, h[id]!!.name)
            assertTrue("the hidden knobs are the model's", h[id]!!.knobs.map { it.id }.containsAll(own.hidden))
        }
        for (own in Firmware.OWN_BLOCKS) assertTrue(own.name, own.id in h.models.keys)
        var differ = 0
        for ((id, a) in s.models) {
            val b = h[id]!!
            if (a.symbol == b.symbol && a.knobs.map { it.id } == b.knobs.map { it.id }) { assertEquals("the knobs they share are the same knobs ($id)", a.knobs, b.knobs); continue }
            differ++
            assertTrue("model $id (${a.symbol} / ${b.symbol})", Firmware.handled(a.symbol, a.knobs.map { it.id }, b.symbol, b.knobs.map { it.id }))
            if (a.symbol == b.symbol) {
                // Line 6's own, in their order: HXtra's sit after them, or before a hidden last one
                val at = Firmware.placed(a.knobs.map { it.id }, b.knobs.map { it.id })!!
                assertEquals("Line 6's knobs are unchanged ($id)", a.knobs, b.knobs.take(at) + b.knobs.drop(at + b.knobs.size - a.knobs.size))
            }
            assertEquals(a.category, b.category)
        }
        assertTrue("the catalogs differ somewhere, or one was copied over the other", differ > 0)
        // and on Line 6's firmware nothing of HXtra's is left
        assertEquals(s.models, s.on(stockUnit, h).models)
        val own = Firmware.OWN_BLOCKS.map { it.id }.toSet()
        fun plain(l: Map<Int, ModelList.Model>) = l.mapValues { it.value.copy(cost = 0) }
        val old = s.on(untold, h).models
        assertEquals("a build that cannot say is older than HXtra's own blocks", plain(h.models - own), plain(old))
        for ((id, m) in s.models) if (m.symbol == h[id]!!.symbol) assertEquals("and counts by Line 6's costs ($id)", m.cost, old[id]!!.cost)
        for (b in Firmware.OWN_BLOCKS) assertEquals(h[b.id], s.on(told(b.feature), h)[b.id])
    }

    private val withBass = ModelList(hxtra.models + (383 to model("HD2_PitchBassistMono", 590, knob("Voice", "int"), knob("On", "bool"), category = "pitch")))

    @Test fun aBlockOfHxtrasOwnIsOfferedOnlyWhenTheBuildListsItsFeature() {
        assertEquals("bassist", Firmware.BASSIST)
        assertEquals("HD2_PitchBassistMono", stock.on(told(Firmware.BASSIST), withBass)[383]!!.symbol)
        assertEquals(590, stock.on(told(Firmware.BASSIST), withBass)[383]!!.cost)
        for (f in listOf(stockUnit, untold, told(), told(Firmware.MORE_BLOCKS))) assertNull(f.toString(), stock.on(f, withBass)[383])
        // any other model only HXtra's catalog has goes to a build that cannot say, as before
        val other = ModelList(hxtra.models + (999 to model("Other", 1)))
        assertEquals("Other", stock.on(untold, other)[999]!!.symbol)
        assertNull(stock.on(told(Firmware.BASSIST), other)[999])
    }
}
