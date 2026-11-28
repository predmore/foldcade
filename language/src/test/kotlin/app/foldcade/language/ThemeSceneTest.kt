package app.foldcade.language

import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.round
import kotlin.math.sin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class ThemeSceneTest {
    private fun afterglow(): ThemeResources = resolveThemeResources(readThemeZip(
        afterglowZip().inputStream(),
    )!!)

    @Test
    fun aBrokenSceneWearsTheInheritedBackdrop() {
        val afterglow = BackgroundMotion("afterglow:ribbons")
        val asked = BackgroundMotion("night:ribbons")
        assertEquals(afterglow, backdropAfterBrokenScene(BackgroundMotion.Off, asked, sceneFileCount = 1, afterglow))
        assertEquals(asked, backdropAfterBrokenScene(asked, asked, sceneFileCount = 1, afterglow))
        assertEquals(BackgroundMotion.Off, backdropAfterBrokenScene(BackgroundMotion.Off, BackgroundMotion.Off, sceneFileCount = 0, afterglow))
        assertEquals(BackgroundMotion.Off, backdropAfterBrokenScene(BackgroundMotion.Off, asked, sceneFileCount = 1, null))
    }

    @Test
    fun referencePackContainsOnlyResourcesAndCompilesEveryScene() {
        val pack = afterglow()
        assertEquals(emptyList<ThemeDiagnostic>(), pack.diagnostics)
        assertEquals(3, pack.scenes.size)
        assertEquals(BackgroundMotion("afterglow:ribbons"), pack.defaultBackground)
        assertNotNull(pack.icons["mark.nintendo-3ds"])
        assertNotNull(pack.icons["button.a.filled"])
        assertNotNull(pack.icons["status.battery.100.charging"])
        assertNotNull(pack.icons["mark.droiddeck"])
        assertNotNull(pack.icons["mark.emulators"])
        assertNotNull(pack.icons["mark.collection-body"])
        assertNotNull(pack.icons["mark.collection-face"])
        assertNotNull(pack.icons["symbol.star"])
        assertNotNull(pack.icons["symbol.two-players"])
        assertNotNull(pack.icons["symbol.nintendo-3ds"])
        // Every build of an app wears its one object.
        assertEquals(pack.icons["app.com.retroarch"]?.file, pack.icons["app.com.retroarch.aarch64"]?.file)
        assertNotNull(pack.icons["app.com.android.chrome"])
        assertNotNull(pack.icons["app.org.azahar_emu.azahar"])
        assertNotNull(pack.icons["symbol.close"])
        assertEquals(afterglowIconSlots(), pack.icons.keys)
    }

    /** Slots in `themes/afterglow/theme.json`, which must name exactly the icon files on disk. */
    private fun afterglowIconSlots(): Set<String> {
        val root = repoRoot()
        val slots = Json.parseToJsonElement(File(root, "themes/afterglow/theme.json").readText())
            .jsonObject.getValue("icons").jsonObject
        val onDisk = File(root, "themes/afterglow/icons")
            .listFiles { file -> file.isFile && file.extension == "xml" }
            .orEmpty()
            .map { "icons/${it.name}" }
            .toSet()
        val referenced = slots.map { (_, icon) -> icon.jsonObject.getValue("file").jsonPrimitive.content }.toSet()
        assertEquals("An icon file fills no slot, or a slot names a missing file", onDisk, referenced)
        return slots.keys
    }

    private fun repoRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: error("user.dir"))
        while (!File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile ?: error("settings.gradle.kts not found")
        return dir
    }

    @Test
    fun themeRibbonsAndStaticBindTheSameGpuInputsAsTheReferenceModel() {
        val pack = afterglow()
        for ((id, mode) in listOf("ribbons" to BackgroundMotion.Ribbons, "static" to BackgroundMotion.Static)) {
            val scene = pack.scenes.getValue(BackgroundMotion("afterglow:$id"))
            val shader = scene.layers.first() as SceneLayer.Shader
            val state = scene.state()
            for (width in listOf(1240f, 1920f)) for (time in listOf(0f, 3.5f, 12f, 21.9f, 47f, 180f)) for (moving in listOf(false, true)) {
                state.update(time.toDouble(), width, 1080f, moving, 0f)
                val expected = RibbonField()
                assertTrue(fieldRibbons(mode, time, width, 1080f, moving, expected))
                fun check(name: String, values: FloatArray) {
                    val actual = shader.uniforms.getValue(name).map { it.evaluate(state.values).toFloat() }.toFloatArray()
                    assertArrayEquals("$id $name at $time", values, actual, 0.0001f)
                }
                check("shape", expected.shape)
                check("drift", expected.drift); check("start", expected.start); check("end", expected.end)
                check("swell", expected.swell); check("reach", floatArrayOf(expected.reach))
            }
        }
    }

    @Test
    fun ribbonsKeepMovingSmoothlyAfterMonthsOfUptime() {
        // Launchers run for weeks between reboots. A Float clock rounds a 1/60s step to
        // nothing after about 12 days; the sweep must still advance by exactly one frame.
        val scene = afterglow().scenes.getValue(BackgroundMotion("afterglow:ribbons"))
        val shader = scene.layers.first() as SceneLayer.Shader
        val drift = shader.uniforms.getValue("drift")
        val state = scene.state()
        val frame = 1.0 / 60.0
        val start = 90.0 * 24 * 60 * 60
        val phases = (0..10).map { step ->
            state.update(start + step * frame, 1920f, 1080f, true, 0f)
            drift.map { it.evaluate(state.values) }
        }
        val expected = 2 * PI * frame / 100.0
        for ((before, after) in phases.zipWithNext()) {
            var turned = after[0] - before[0]
            turned -= 2 * PI * round(turned / (2 * PI))
            assertEquals(expected, turned, 1e-9)
            for (strand in 0 until 3) assertTrue("pulse ${after[strand * 4 + 2]}", after[strand * 4 + 2] in 0.0..1.0)
        }
    }

    @Test
    fun eachSeedShowsItsOwnMomentOfEveryScene() {
        val pack = afterglow()
        for (id in listOf("ribbons", "static", "embers")) {
            val scene = pack.scenes.getValue(BackgroundMotion("afterglow:$id"))
            fun inputs(seed: Double, time: Double): List<Double> {
                val state = scene.state(seed).apply { update(time, 1240f, 1080f, true, 0f) }
                return scene.layers.flatMap { layer ->
                    (0 until layer.repeat).flatMap { index ->
                        state.instance(index)
                        when (layer) {
                            is SceneLayer.Shader -> layer.uniforms.values.flatten()
                            is SceneLayer.Disc -> listOf(layer.x, layer.y, layer.along) + layer.color
                            is SceneLayer.Line -> listOf(layer.y)
                            is SceneLayer.Image -> emptyList()
                        }.map { it.evaluate(state.values) }
                    }
                }
            }
            for (time in listOf(0.0, 47.0, 900.0)) {
                val one = inputs(0.25, time)
                assertNotEquals("$id two seeds at $time", one, inputs(0.75, time))
                assertEquals("$id is deterministic for a seed", one, inputs(0.25, time))
            }
        }
    }

    @Test
    fun aSceneThatDeclaresItsOwnSeedKeepsIt() {
        val scene = parseThemeScene("""{"version":1,"id":"own","name":"Own",
          "variables":{"seed":17,"twice":"seed * 2"},"layers":[]}""", "own.json", emptyMap())!!
        val state = scene.state(0.4).apply { update(3.0, 100f, 100f, true, 0f) }
        assertEquals(34.0, state.values[scene.symbols.index("twice")], 1e-9)
    }

    @Test
    fun scenesExtendABaseSceneByOverridingVariablesAndReusingLayers() {
        val shader = "uniform float gain; half4 main(float2 p) { return half4(gain); }".toByteArray()
        val base = """{"version":1,"id":"base","name":"Base","frameRate":30,
          "variables":{"pace":"time","gain":"pace * 2"},
          "layers":[{"name":"sky","type":"shader","file":"sky.agsl","uniforms":{"gain":"gain"}},
                    {"name":"dot","type":"disc","radius":2,"color":[1,1,1,1]}]}""".toByteArray()
        val child = """{"version":1,"extends":"base.json","id":"child","name":"Child","frameRate":1,
          "variables":{"pace":"time / 10","extra":"gain + 1"},"layers":["sky"]}"""
        val entries = mapOf("base.json" to base, "sky.agsl" to shader)
        val scene = parseThemeScene(child, "child.json", entries)!!
        assertEquals(listOf("sky"), scene.layers.map { it.name })
        val state = scene.state().apply { update(20.0, 100f, 100f, true, 0f) }
        // The override keeps the base's position, so the base's later gain sees it.
        assertEquals(4.0, state.values[scene.symbols.index("gain")], 1e-9)
        assertEquals(5.0, state.values[scene.symbols.index("extra")], 1e-9)
        assertEquals(1f, scene.frameRate.evaluate(state.values).toFloat(), 0f)
        assertEquals(2, parseThemeScene(child.replace(""","layers":["sky"]""", ""), "child.json", entries)!!.layers.size)
        for ((text, message) in listOf(
            child.replace("\"sky\"]", "\"moon\"]") to "no layer named 'moon'",
            child.replace("base.json", "gone.json") to "Missing base scene 'gone.json'",
            child.replace("base.json", "child.json") to "loops",
            """{"version":1,"id":"lone","name":"Lone","layers":["sky"]}""" to "only a scene that extends another",
        )) {
            val diagnostics = mutableListOf<ThemeDiagnostic>()
            assertNull(parseThemeScene(text, "child.json", entries + ("child.json" to text.toByteArray()), diagnostics::add))
            assertTrue(diagnostics.single().message, diagnostics.single().message.contains(message))
        }
    }

    @Test
    fun authoredBeadAndShimmerPreservePositionsColorsAndVisibility() {
        val scene = afterglow().scenes.getValue(BackgroundMotion("afterglow:ribbons"))
        val state = scene.state()
        val bead = scene.layers[1] as SceneLayer.Disc
        val sampler = ScenePathSampler(bead.path!!, scene)
        val shimmer = scene.layers[2] as SceneLayer.Disc
        for (width in listOf(1240f, 1920f)) for (time in listOf(0f, 0.5f, 3.5f, 7.8f, 10f, 13.7f, 25.5f, 47.5f)) {
            state.update(time.toDouble(), width, 1080f, true, 0f)
            val previous = BackdropFrame()
            layoutBackdrop(BackgroundMotion.Ribbons, time, width, 1080f, true, previous)
            for ((spec, kind) in listOf(bead to MarkKind.Bead, shimmer to MarkKind.Shimmer)) {
                val expected = previous.discs.take(previous.discCount).firstOrNull { it.kind == kind }
                assertEquals(expected != null, spec.color[3].evaluate(state.values).toFloat() > 0f)
                if (expected != null) {
                    val x: Float; val y: Float
                    if (spec.path != null) {
                        sampler.sample(state.values, spec.along.evaluate(state.values).toFloat()); x = sampler.x; y = sampler.y
                    } else { x = spec.x.evaluate(state.values).toFloat(); y = spec.y.evaluate(state.values).toFloat() }
                    assertEquals(expected.cx, x, 0.01f); assertEquals(expected.cy, y, 0.01f)
                    listOf(expected.red, expected.green, expected.blue).forEachIndexed { index, value ->
                        assertEquals(value.toFloat(), spec.color[index].evaluate(state.values).toFloat() * 255f, 1.01f)
                    }
                }
            }
        }
    }

    @Test
    fun authoredEmbersPreserveEachParticleAndHorizon() {
        val scene = afterglow().scenes.getValue(BackgroundMotion("afterglow:embers"))
        val state = scene.state()
        val line = scene.layers[0] as SceneLayer.Line
        val disc = scene.layers[1] as SceneLayer.Disc
        for (time in listOf(0f, 12f, 60f, 120f)) {
            state.update(time.toDouble(), 1240f, 1080f, true, 1f)
            val previous = BackdropFrame()
            layoutBackdrop(BackgroundMotion.Embers, time, 1240f, 1080f, true, previous)
            repeat(line.repeat) { index ->
                state.instance(index)
                assertEquals(previous.lines[index].y[0], line.y.evaluate(state.values).toFloat(), 0.01f)
            }
            repeat(disc.repeat) { index ->
                state.instance(index)
                assertEquals(previous.discs[index].cx, disc.x.evaluate(state.values).toFloat(), 0.01f)
                assertEquals(previous.discs[index].cy, disc.y.evaluate(state.values).toFloat(), 0.01f)
            }
        }
    }

    @Test
    fun afterglowSlidesWithTheGridAsACameraWould() {
        val pack = afterglow()
        val width = 1240f
        val slid = width * 0.3f
        fun at(scene: ThemeScene, scroll: Float) = scene.state().apply {
            update(12.0, width, 1080f, true, 1f, live = SceneLive(scroll = scroll))
        }
        val ribbons = pack.scenes.getValue(BackgroundMotion("afterglow:ribbons"))
        assertTrue(ribbons.reads("scroll"))
        val shader = ribbons.layers.first() as SceneLayer.Shader
        assertEquals(0.3f, shader.uniforms.getValue("slide").single().evaluate(at(ribbons, slid).values).toFloat(), 0.0001f)
        // The strand that sat 30% across now meets the left edge.
        val still = at(ribbons, 0f).values
        val moved = at(ribbons, slid).values
        for (strand in listOf("y0", "y1", "y2")) {
            val slot = ribbons.symbols.index(strand)
            still[ribbons.symbols.index("u")] = 0.3
            moved[ribbons.symbols.index("u")] = 0.0
            ribbons.variables.forEach { (index, expression) -> still[index] = expression.evaluate(still); moved[index] = expression.evaluate(moved) }
            assertEquals(strand, still[slot], moved[slot], 0.000001)
        }
        val shimmer = ribbons.layers[2] as SceneLayer.Disc
        // The shimmer slides too, and one pushed off the left comes round past the right edge.
        val sat = shimmer.x.evaluate(at(ribbons, 0f).values).toFloat() - slid
        assertEquals(if (sat < -0.1f * width) sat + 1.2f * width else sat, shimmer.x.evaluate(at(ribbons, slid).values).toFloat(), 0.01f)
        // Embers keep their places on the world, coming round off screen.
        val embers = pack.scenes.getValue(BackgroundMotion("afterglow:embers"))
        val disc = embers.layers[1] as SceneLayer.Disc
        val before = at(embers, 0f)
        val after = at(embers, slid)
        repeat(disc.repeat) { index ->
            before.instance(index); after.instance(index)
            val x0 = disc.x.evaluate(before.values).toFloat()
            val x1 = disc.x.evaluate(after.values).toFloat()
            val shift = x0 - x1
            assertTrue("ember $index moved ${shift}px", abs(shift - slid) < 0.01f || abs(shift - slid + width * 1.1f) < 0.01f)
        }
    }

    @Test
    fun theBeadRidesItsRibbonWhileTheGridSlides() {
        val ribbons = afterglow().scenes.getValue(BackgroundMotion("afterglow:ribbons"))
        val bead = ribbons.layers[1] as SceneLayer.Disc
        val sampler = ScenePathSampler(bead.path!!, ribbons)
        val width = 1240f
        val height = 1080f
        val u = ribbons.symbols.index("u")
        val strand = ribbons.symbols.index("strand")
        // The ribbon's height at screen x, as the shader draws it at this scroll.
        fun ribbonAt(time: Double, scroll: Float, x: Float): Double {
            val now = ribbons.state().apply { update(time, width, height, true, 1f, live = SceneLive(scroll = scroll)) }.values
            now[u] = (x / width).toDouble()
            ribbons.variables.forEach { (slot, expression) -> now[slot] = expression.evaluate(now) }
            val name = "y${now[strand].toInt()}"
            return height * now[ribbons.symbols.index(name)]
        }
        for (turn in 0 until 3) {
            val state = ribbons.state()
            val start = 22.0 * turn + 0.2
            val still = ribbons.state()
            state.update(start, width, height, true, 1f, live = SceneLive(scroll = 0f))
            still.update(start, width, height, true, 1f, live = SceneLive(scroll = 0f))
            for ((time, scroll) in listOf(2.0 to 80f, 4.0 to 310f, 6.0 to -150f)) {
                still.update(22.0 * turn + time, width, height, true, 1f, live = SceneLive(scroll = 0f))
                sampler.sample(still.values, bead.along.evaluate(still.values).toFloat())
                val x = sampler.x; val y = sampler.y
                state.update(22.0 * turn + time, width, height, true, 1f, live = SceneLive(scroll = scroll))
                sampler.sample(state.values, bead.along.evaluate(state.values).toFloat())
                // Slid with the ribbon as the camera moved, and still on it.
                assertEquals("turn $turn at $time", x - scroll, sampler.x, 0.5f)
                assertEquals("turn $turn at $time", y, sampler.y, 0.5f)
                assertEquals("turn $turn at $time", ribbonAt(22.0 * turn + time, scroll, sampler.x), sampler.y.toDouble(), 2.0)
            }
            // The next trip starts at the left edge again, wherever the grid has got to.
            val fade = ribbons.symbols.index("beadFade")
            var next = 22.0 * turn + 12.0
            do {
                next += 1.0 / 60
                state.update(next, width, height, true, 1f, live = SceneLive(scroll = 500f))
            } while (state.values[fade] <= 0.0)
            sampler.sample(state.values, bead.along.evaluate(state.values).toFloat())
            assertTrue("next trip starts at ${sampler.x}", sampler.x in 0f..width * 0.05f)
        }
    }

    @Test
    fun theBeadCrossesTheWholeScreenHoweverTheGridScrollsMidTrip() {
        val ribbons = afterglow().scenes.getValue(BackgroundMotion("afterglow:ribbons"))
        val bead = ribbons.layers[1] as SceneLayer.Disc
        val sampler = ScenePathSampler(bead.path!!, ribbons)
        val width = 1240f
        val height = 1080f
        val fade = ribbons.symbols.index("beadFade")
        val shader = ribbons.layers[0] as SceneLayer.Shader
        // The strand the shader draws at screen x, at this frame's slide.
        fun ribbonAt(values: DoubleArray, x: Float): Double {
            val shape = shader.uniforms.getValue("shape").map { it.evaluate(values) }
            val drift = shader.uniforms.getValue("drift").map { it.evaluate(values) }
            val i = values[ribbons.symbols.index("strand")].toInt()
            val u = x / width + values[ribbons.symbols.index("slide")]
            return height * (shape[i * 4] + shape[i * 4 + 1] * sin(2 * PI * u * drift[i * 4 + 3] + drift[i * 4]) +
                shape[i * 4 + 2] * sin(2 * PI * u * shape[i * 4 + 3] + drift[i * 4 + 1]))
        }
        // The grid slides `by` widths, starting `at` seconds into the run, over `over` seconds.
        data class Slide(val at: Double, val by: Float, val over: Double)
        fun scrolled(slides: List<Slide>, time: Double) =
            slides.sumOf { (width * it.by * ((time - it.at) / it.over).coerceIn(0.0, 1.0)).toDouble() }.toFloat()
        // Mid-trip the grid slides right or left, gently or in a quick fling of many columns,
        // pauses and slides on, or goes back the way it came.
        val cases = listOf(
            listOf(Slide(3.0, 1.5f, 2.0)), listOf(Slide(3.0, 0.4f, 2.0)), listOf(Slide(3.0, -1f, 2.0)),
            listOf(Slide(3.0, 3f, 1.0)), listOf(Slide(3.0, 2f, 1.0)), listOf(Slide(3.0, 1.2f, 1.0)),
            listOf(Slide(3.0, 2.25f, 1.0), Slide(14.0, 0.5f, 0.5)),
            listOf(Slide(3.0, 1.4f, 1.0), Slide(16.0, 0.3f, 0.5)),
            listOf(Slide(3.0, 1.4f, 1.0), Slide(12.0, 0.6f, 0.5), Slide(20.0, 0.8f, 0.5)),
            listOf(Slide(3.0, 1.5f, 1.0), Slide(6.0, -1.5f, 1.0)),
            listOf(Slide(1.0, 6f, 3.0)), listOf(Slide(1.0, -6f, 3.0)),
        )
        for (slides in cases) {
            val state = ribbons.state()
            var time = 0.2
            var last: Pair<Float, Float>? = null
            var lastShown = 0.0
            var furthest = 0f
            var frames = 0
            while (time < 45.0) {
                val scroll = scrolled(slides, time)
                state.update(time, width, height, true, 1f, live = SceneLive(scroll = scroll))
                sampler.sample(state.values, bead.along.evaluate(state.values).toFloat())
                val shown = state.values[fade]
                val now = sampler.x to sampler.y
                if (shown > 0.0) {
                    frames++
                    last?.let { (x, y) ->
                        val slide = scroll - scrolled(slides, time - 1.0 / 60)
                        assertTrue("$slides: bead jumped at $time", hypot(now.first - (x - slide), now.second - y) < 6f)
                    }
                    assertEquals("$slides: on its strand at $time", ribbonAt(state.values, sampler.x), sampler.y.toDouble(), 2.0)
                    if (shown > 0.05) furthest = maxOf(furthest, sampler.x)
                    assertTrue("$slides: past the right edge at $time", sampler.x < width * 1.1f)
                    assertTrue("$slides: past the left edge at $time", sampler.x > -width * 0.1f)
                }
                // It only fades in or out at an edge of the screen, never part way across it.
                val crossed = (lastShown > 0.05) != (shown > 0.05)
                val at = (if (shown > 0.05) now else last)?.first
                if (crossed && at != null && at in 0f..width) {
                    assertTrue("$slides: faded at ${at / width} of the screen at $time", at < 0.15f * width || at > 0.85f * width)
                }
                last = if (shown > 0.0) now else null
                lastShown = shown
                time += 1.0 / 60
            }
            assertTrue("$slides: the bead showed", frames > 60)
            assertTrue("$slides: got to ${furthest / width} of the screen", furthest > 0.85f * width)
        }
    }

    @Test
    fun independentIconProvidersKeepBackgroundAssetsOwnedByTheirOriginalPack() {
        val base = afterglow()
        val icon = ThemeIconAsset("ink", "ink.png", byteArrayOf(1), null, false)
        val overlay = base.copy(id = "ink", icons = mapOf("mark.nintendo-3ds" to icon), scenes = emptyMap())
        val composition = ThemeComposition(base, overlay)
        assertSame(icon, composition.iconCandidates("mark.nintendo-3ds").first())
        assertEquals("afterglow", composition.iconCandidates("mark.folder").first().owner)
        assertEquals(3, base.scenes.size)
        assertEquals(listOf("ink", "afterglow"), composition.iconCandidates("mark.nintendo-3ds").map { it.owner })
    }

    @Test
    fun invalidScenesReportTheirAssetAndLayerWithoutDiscardingOtherCategories() {
        val diagnostics = mutableListOf<ThemeDiagnostic>()
        val scene = parseThemeScene("""{"version":1,"id":"bad","name":"Bad","layers":[{"name":"sparks","type":"disc","x":"missing + 1"}]}""", "scenes/bad.json", emptyMap(), diagnostics::add)
        assertNull(scene)
        assertEquals("scenes/bad.json", diagnostics.single().source)
        assertTrue(diagnostics.single().message.contains("sparks"))
        assertTrue(diagnostics.single().message.contains("missing"))
        assertNull(parseThemeJson("""{"name":"Bad","version":{}}"""))
    }

    @Test
    fun legacyBackgroundChoicesMigrateAndNewPackIdsAreStable() {
        val choices = listOf(BackgroundChoice(BackgroundMotion("afterglow:ribbons"), "Ribbons"), BackgroundChoice(BackgroundMotion.Off, "Off"))
        assertEquals(BackgroundMotion("afterglow:ribbons"), resolveBackgroundChoice(BackgroundMotion.Ribbons, choices, BackgroundMotion.Off))
        assertEquals(BackgroundMotion.Off, resolveBackgroundChoice(BackgroundMotion("missing:scene"), choices, BackgroundMotion.Off))
        assertEquals(BackgroundMotion("aurora:stars"), BackgroundMotion.fromWire("aurora:stars"))
        val both = choices + BackgroundChoice(BackgroundMotion("other:ribbons"), "Other")
        assertEquals(BackgroundMotion.Off, resolveBackgroundChoice(BackgroundMotion.Ribbons, both, BackgroundMotion.Off))
    }

    @Test
    fun expressionsCompileOnceAndSupportConditionalTracksWithoutApplicationCallbacks() {
        val symbols = AnimationSymbols()
        val time = symbols.define("time")
        val expression = symbols.compile("if(time > 0, sin(pi / 2) * 4 + 2, 1 / 0)")
        val values = DoubleArray(symbols.size)
        values[time] = 2.0
        assertEquals(6.0, expression.evaluate(values), 0.0001)
        values[time] = 3.0
        assertEquals(6.0, expression.evaluate(values), 0.0001)
        try { symbols.compile("launchGame(time)"); fail("Application functions must not resolve") } catch (_: IllegalStateException) {}
    }

    @Test
    fun novelSceneIdsCanBeManifestDefaultsAndNamespacesRoundTrip() {
        val scene = """{"version":1,"id":"aurora","name":"Aurora","layers":[]}""".toByteArray()
        for (default in listOf("aurora", "night:aurora")) {
            val manifest = """{"version":2,"id":"night","name":"Night","backgroundMotion":"$default","scenes":["aurora.json"]}"""
            val pack = resolveThemeResources(ThemeZip(parseThemeJson(manifest)!!, mapOf("aurora.json" to scene)))
            assertEquals(BackgroundMotion("night:aurora"), pack.defaultBackground)
            assertEquals(pack.defaultBackground, BackgroundMotion.fromWire(pack.defaultBackground.wire))
        }
        assertNull(parseThemeJson("""{"version":2,"id":"night sky","name":"Night"}"""))
    }

    @Test
    fun keyframesLoopInBothTimeDirectionsAndNonLoopingTracksHoldTheirEndpoints() {
        val scene = parseThemeScene("""{
          "version":1,"id":"tracks","name":"Tracks",
          "variables":{
            "looped":{"keyframes":[[0,0],[1,10],[2,0]]},
            "held":{"keyframes":[[0,2],[1,6]],"loop":false},
            "smooth":{"keyframes":[[0,0],[1,1]],"loop":false,"easing":"smooth"},
            "offset":{"keyframes":[[0,0],[1,10],[2,0]],"time":"time + index * 0.5"}
          },"layers":[]
        }""", "tracks.json", emptyMap())!!
        val state = scene.state()
        fun value(name: String) = state.values[scene.symbols.index(name)].toFloat()
        state.update(-0.5, 100f, 100f, true, 0f)
        assertEquals(5f, value("looped"), 0.0001f)
        assertEquals(2f, value("held"), 0.0001f)
        state.update(0.25, 100f, 100f, true, 0f)
        assertEquals(2.5f, value("looped"), 0.0001f)
        assertEquals(3f, value("held"), 0.0001f)
        assertEquals(0.15625f, value("smooth"), 0.0001f)
        state.instance(1)
        assertEquals(7.5f, value("offset"), 0.0001f)
        state.update(2.0, 100f, 100f, true, 0f)
        assertEquals(0f, value("looped"), 0.0001f)
        assertEquals(6f, value("held"), 0.0001f)
        assertNull(parseThemeScene("""{"version":1,"id":"bad","name":"Bad","variables":{"x":{"keyframes":[[1,0],[1,2]]}},"layers":[]}""", "duplicate-times.json", emptyMap()))
    }

    @Test
    fun imageLayersAndShaderInputsResolveOnlyWithinTheOwningArchive() {
        val texture = byteArrayOf(1, 2, 3)
        val shader = "uniform shader picture; half4 main(float2 p) { return picture.eval(p); }".toByteArray()
        val text = """{"version":1,"id":"texture","name":"Texture","layers":[
          {"type":"shader","name":"sky","file":"sky.agsl","inputs":{"picture":"sky.png"}},
          {"type":"image","file":"sky.png","width":"width / 2","alpha":0.5}
        ]}"""
        val scene = parseThemeScene(text, "texture.json", mapOf("sky.agsl" to shader, "sky.png" to texture))!!
        assertSame(texture, scene.textures.getValue("sky.png"))
        assertEquals(mapOf("picture" to "sky.png"), (scene.layers[0] as SceneLayer.Shader).inputs)
        val state = scene.state().apply { update(0.0, 1920f, 1080f, false, 0f) }
        assertEquals(960f, (scene.layers[1] as SceneLayer.Image).width.evaluate(state.values).toFloat(), 0.0001f)
        val diagnostics = mutableListOf<ThemeDiagnostic>()
        assertNull(parseThemeScene(text, "texture.json", mapOf("sky.agsl" to shader), diagnostics::add))
        assertTrue(diagnostics.single().message.contains("sky: Missing asset 'sky.png'"))
    }
}
