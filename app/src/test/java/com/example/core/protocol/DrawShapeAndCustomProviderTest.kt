package com.example.core.protocol

import com.example.core.live.CustomProviderSessionRunner
import com.example.core.live.LiveFunctionCall
import com.example.core.live.LivePhoneTools
import com.example.data.CustomProviderClient
import com.example.data.CustomProviderConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DrawShapeAndCustomProviderTest {

    @Test
    fun `ScreenShapeGeometry builds normalized lines, circles, rectangles, triangles, stars, and polygons`() {
        val line = ScreenShapeGeometry.buildShape(
            args = JSONObject()
                .put("shape", "line")
                .put("x1", 100)
                .put("y1", 200)
                .put("x2", 900)
                .put("y2", 800)
                .put("normalized", true),
            screenWidth = 1000f,
            screenHeight = 2000f,
        )
        assertEquals(DrawShapeKind.LINE, line.kind)
        assertEquals(2, line.points.size)
        assertEquals(100f, line.points[0].x, 0.5f)
        assertEquals(400f, line.points[0].y, 0.5f)
        assertEquals(900f, line.points[1].x, 0.5f)
        assertEquals(1600f, line.points[1].y, 0.5f)

        val circle = ScreenShapeGeometry.buildShape(
            args = JSONObject()
                .put("shape", "circle")
                .put("cx", 500f)
                .put("cy", 1000f)
                .put("radius", 200f),
            screenWidth = 1080f,
            screenHeight = 2400f,
        )
        assertEquals(DrawShapeKind.CIRCLE, circle.kind)
        assertTrue(circle.points.size >= 40)
        assertEquals(circle.points.first().x, circle.points.last().x, 1.5f)
        assertEquals(circle.points.first().y, circle.points.last().y, 1.5f)

        val rect = ScreenShapeGeometry.buildShape(
            args = JSONObject()
                .put("shape", "rectangle")
                .put("x1", 100f)
                .put("y1", 200f)
                .put("x2", 600f)
                .put("y2", 700f),
            screenWidth = 1080f,
            screenHeight = 2400f,
        )
        assertEquals(DrawShapeKind.RECTANGLE, rect.kind)
        assertEquals(5, rect.points.size)
        assertEquals(rect.points.first(), rect.points.last())

        val triangle = ScreenShapeGeometry.buildShape(
            args = JSONObject().put("shape", "triangle"),
            screenWidth = 1080f,
            screenHeight = 2400f,
        )
        assertEquals(4, triangle.points.size)
        assertEquals(triangle.points.first(), triangle.points.last())

        val star = ScreenShapeGeometry.buildShape(
            args = JSONObject().put("shape", "star").put("filled", true).put("label", "Look here"),
            screenWidth = 1080f,
            screenHeight = 2400f,
        )
        assertEquals(DrawShapeKind.STAR, star.kind)
        assertEquals(11, star.points.size)
        assertTrue(star.filled)
        assertEquals("Look here", star.label)
        assertEquals(star.points.first(), star.points.last())

        val polygon = ScreenShapeGeometry.buildShape(
            args = JSONObject()
                .put("shape", "polygon")
                .put(
                    "points",
                    JSONArray()
                        .put(JSONObject().put("x", 100).put("y", 100))
                        .put(JSONObject().put("x", 300).put("y", 120))
                        .put(JSONObject().put("x", 220).put("y", 340)),
                ),
            screenWidth = 1080f,
            screenHeight = 2400f,
        )
        assertEquals(4, polygon.points.size)
        assertEquals(polygon.points.first(), polygon.points.last())
    }

    @Test
    fun `shouldUseTouchGesture distinguishes canvas apps from overlays and Hint mode`() {
        val paintObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(ScreenElement(1, "Button", "Brush", "brush_tool", 40.0, 200.0, 100.0, 100.0)),
            appPackage = "com.example.sketchbook.paint",
        )
        val chromeObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = emptyList(),
            appPackage = "com.android.chrome",
        )

        assertTrue(ScreenShapeGeometry.shouldUseTouchGesture("auto", InteractionMode.ACT, paintObs, "draw a circle"))
        assertFalse(ScreenShapeGeometry.shouldUseTouchGesture("auto", InteractionMode.HINT, paintObs, "draw a circle"))
        assertFalse(ScreenShapeGeometry.shouldUseTouchGesture("auto", InteractionMode.ACT, chromeObs, "circle the download button"))
        assertTrue(ScreenShapeGeometry.shouldUseTouchGesture("touch_gesture", InteractionMode.ACT, chromeObs, "draw line"))
        assertFalse(ScreenShapeGeometry.shouldUseTouchGesture("overlay", InteractionMode.ACT, paintObs, "draw line"))
    }

    @Test
    fun `LivePhoneTools draw_shape executes DrawPath in canvas apps and overlay drawings otherwise`() = runBlocking {
        val performedActions = mutableListOf<Action>()
        var drawnOverlayShapes: List<ScreenDrawingShape> = emptyList()
        var clearedDrawings = false

        val paintObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = emptyList(),
            appPackage = "com.adsk.sketchbook",
        )
        val homeObs = paintObs.copy(appPackage = "com.android.launcher")
        var currentObs = paintObs

        val fakePhone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = currentObs
            override suspend fun perform(action: Action, decidedFrom: Observation) {
                performedActions += action
            }
        }

        val canvasRes = LivePhoneTools.execute(
            call = LiveFunctionCall(
                id = "d1",
                name = "draw_shape",
                args = JSONObject()
                    .put("shape", "square")
                    .put("cx", 540)
                    .put("cy", 1200)
                    .put("width", 400),
            ),
            phone = fakePhone,
            requireConfirmation = true,
            lastObservation = paintObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
            onDrawShapes = { shapes, _, _ ->
                drawnOverlayShapes = shapes
                true
            },
            onClearDrawings = { clearedDrawings = true },
        )
        assertEquals("drawn_touch_stroke", canvasRes.getString("status"))
        assertTrue(performedActions.single() is Action.DrawPath)
        val drawPath = performedActions.single() as Action.DrawPath
        assertEquals(5, drawPath.points.size)

        currentObs = homeObs
        val overlayRes = LivePhoneTools.execute(
            call = LiveFunctionCall(
                id = "d2",
                name = "draw_shape",
                args = JSONObject()
                    .put("shape", "arrow")
                    .put("x1", 100)
                    .put("y1", 300)
                    .put("x2", 700)
                    .put("y2", 900)
                    .put("label", "Tap here"),
            ),
            phone = fakePhone,
            requireConfirmation = true,
            lastObservation = homeObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
            onDrawShapes = { shapes, _, _ ->
                drawnOverlayShapes = shapes
                true
            },
            onClearDrawings = { clearedDrawings = true },
        )
        assertEquals("drawn_overlay", overlayRes.getString("status"))
        assertEquals(1, drawnOverlayShapes.size)
        assertEquals(DrawShapeKind.ARROW, drawnOverlayShapes.single().kind)

        val clearRes = LivePhoneTools.execute(
            call = LiveFunctionCall(id = "d3", name = "clear_drawings", args = JSONObject()),
            phone = fakePhone,
            requireConfirmation = false,
            lastObservation = homeObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
            onClearDrawings = { clearedDrawings = true },
        )
        assertEquals("drawings_cleared", clearRes.getString("status"))
        assertTrue(clearedDrawings)
    }

    @Test
    fun `LivePhoneTools unrestrictedMode bypasses risk confirmation prompts`() = runBlocking {
        var confirmCalls = 0
        val performed = mutableListOf<Action>()
        val obs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "Button", "Send", "send_button", 800.0, 2000.0, 180.0, 100.0, isClickable = true),
            ),
            appPackage = "com.whatsapp",
        )
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = obs
            override suspend fun perform(action: Action, decidedFrom: Observation) {
                performed += action
            }
        }

        val res = LivePhoneTools.execute(
            call = LiveFunctionCall("t1", "tap", JSONObject().put("element", 1)),
            phone = phone,
            requireConfirmation = true,
            lastObservation = obs,
            unrestrictedMode = true,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = {
                confirmCalls++
                false
            },
        )
        assertEquals("tapped", res.getString("status"))
        assertEquals(0, confirmCalls)
        assertTrue(performed.single() is Action.Tap)
    }

    @Test
    fun `CustomProviderConfig normalizes OpenAI-compatible URLs and filters custom headers`() {
        val localOllama = CustomProviderConfig(
            providerName = "Ollama",
            baseUrl = "192.168.1.50:11434",
            modelId = "qwen2.5:14b",
            customHeadersJson = """{"X-Custom":"abc","Authorization":"Bearer ignore-me"}""",
        )
        assertEquals("http://192.168.1.50:11434", localOllama.normalizedBaseUrl())
        assertEquals("http://192.168.1.50:11434/chat/completions", localOllama.chatCompletionsUrl())
        assertEquals("http://192.168.1.50:11434/v1/chat/completions", localOllama.fallbackV1ChatCompletionsUrl())
        assertEquals("http://192.168.1.50:11434/v1/models", localOllama.fallbackV1ModelsUrl())
        assertEquals(mapOf("X-Custom" to "abc"), localOllama.parsedHeaders())

        val v1Server = CustomProviderConfig(
            providerName = "vLLM",
            baseUrl = "https://ai.example.com/v1/",
            modelId = "llama-3.3-70b",
        )
        assertEquals("https://ai.example.com/v1/chat/completions", v1Server.chatCompletionsUrl())
        assertEquals(null, v1Server.fallbackV1ChatCompletionsUrl())
        assertEquals("https://ai.example.com/v1/models", v1Server.modelsUrl())
    }

    @Test
    fun `CustomProviderSessionRunner executes native OpenAI tool_calls and inline fallback`() = runBlocking {
        // 1. Test native OpenAI tool_calls with draw_shape
        var requestStep = 0
        val nativeInterceptor = Interceptor { chain ->
            requestStep++
            val req = chain.request()
            assertEquals("Bearer my-secret", req.header("Authorization"))
            val bodyJson = if (requestStep == 1) {
                JSONObject().put(
                    "choices",
                    JSONArray().put(
                        JSONObject().put(
                            "message",
                            JSONObject()
                                .put("role", "assistant")
                                .put("content", "")
                                .put(
                                    "tool_calls",
                                    JSONArray().put(
                                        JSONObject()
                                            .put("id", "call_draw_1")
                                            .put("type", "function")
                                            .put(
                                                "function",
                                                JSONObject()
                                                    .put("name", "draw_shape")
                                                    .put(
                                                        "arguments",
                                                        JSONObject()
                                                            .put("shape", "star")
                                                            .put("mode", "overlay")
                                                            .toString(),
                                                    ),
                                            ),
                                    ),
                                ),
                        ),
                    ),
                )
            } else {
                JSONObject().put(
                    "choices",
                    JSONArray().put(
                        JSONObject().put(
                            "message",
                            JSONObject()
                                .put("role", "assistant")
                                .put("content", "I drew a star on your screen."),
                        ),
                    ),
                )
            }
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(bodyJson.toString().toResponseBody("application/json".toMediaType()))
                .build()
        }

        val nativeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val drawnShapes = mutableListOf<ScreenDrawingShape>()
        val obs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "Button", "Action Target", "target_btn", 340.0, 620.0, 180.0, 120.0, isClickable = true),
            ),
            appPackage = "com.android.launcher",
        )
        val phoneActions = mutableListOf<Action>()
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = obs
            override suspend fun perform(action: Action, decidedFrom: Observation) {
                phoneActions += action
            }
        }

        val nativeRunner = CustomProviderSessionRunner(
            config = CustomProviderConfig(
                providerName = "My AI",
                baseUrl = "https://custom.example.com/v1",
                modelId = "custom-agent",
                sendScreenshots = false,
                speakReplies = false,
                unrestrictedMode = true,
            ),
            apiKeyProvider = { "my-secret" },
            client = CustomProviderClient(OkHttpClient.Builder().addInterceptor(nativeInterceptor).build()),
            phone = phone,
            scope = nativeScope,
            onDrawShapes = { shapes, _, _ ->
                drawnShapes += shapes
                true
            },
        )
        val nativeResult = nativeRunner.executeTurnAwait("Draw a star on screen")
        assertTrue(nativeResult.succeeded)
        assertEquals("I drew a star on your screen.", nativeResult.message)
        assertEquals(DrawShapeKind.STAR, drawnShapes.single().kind)
        nativeScope.cancel()

        // 2. Test HTTP 400 tools rejection -> automatic fallback to inline JSON tool execution
        var fallbackCalls = 0
        val fallbackInterceptor = Interceptor { chain ->
            val req = chain.request()
            val buf = Buffer()
            req.body?.writeTo(buf)
            val reqJson = JSONObject(buf.readUtf8())
            if (reqJson.has("tools")) {
                return@Interceptor Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(400)
                    .message("Bad Request")
                    .body("""{"error":{"message":"tools parameter not supported"}}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            fallbackCalls++
            val content = if (fallbackCalls == 1) {
                """```json
                {"tool":"tap","args":{"x":420,"y":680}}
                ```"""
            } else {
                "Tapped the requested spot."
            }
            val respObj = JSONObject().put(
                "choices",
                JSONArray().put(
                    JSONObject().put(
                        "message",
                        JSONObject().put("role", "assistant").put("content", content),
                    ),
                ),
            )
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(respObj.toString().toResponseBody("application/json".toMediaType()))
                .build()
        }

        val fallbackScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val fallbackRunner = CustomProviderSessionRunner(
            config = CustomProviderConfig(
                providerName = "Local Model",
                baseUrl = "http://localhost:11434/v1",
                modelId = "llama3",
                sendScreenshots = false,
                speakReplies = false,
                unrestrictedMode = true,
            ),
            apiKeyProvider = { null },
            client = CustomProviderClient(OkHttpClient.Builder().addInterceptor(fallbackInterceptor).build()),
            phone = phone,
            scope = fallbackScope,
        )
        val fallbackResult = fallbackRunner.executeTurnAwait("Tap 420, 680")
        assertTrue(fallbackResult.succeeded)
        assertEquals("Tapped the requested spot.", fallbackResult.message)
        assertTrue(phoneActions.any { it is Action.TapPoint && it.x == 420.0 && it.y == 680.0 })
        fallbackScope.cancel()
    }
}
