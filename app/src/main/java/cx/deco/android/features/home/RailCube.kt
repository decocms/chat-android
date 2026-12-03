package cx.deco.android.features.home

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import cx.deco.android.R
import cx.deco.android.designsystem.decoDark
import cx.deco.android.designsystem.rememberReducedMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The rail's home mark (web RailCube.svelte + cube.ts `mountRailCube`): the agent's cube, small. It stands still, and
 * turns slowly while an agent works in one of your rooms; when the work stops it finishes the turn it is in and rests.
 * Drawn by the web's own shader ([CUBE_AGSL], from cubeShader.ts) on Android 13+; before that, and with reduced
 * motion, it stays still and the rail shows the rooms' ✻ instead ([RailCube.indicator]).
 */
object RailCube {
    const val TURN = (2 * PI).toFloat()
    /** One turn every 6 s, as on the web. */
    const val SPEED = TURN / 6f
    /** The longest step one frame may take (web: 50 ms), so a stalled frame does not jump. */
    const val MAX_DT = 0.05f
    /** The web's canvas is 48px on a 36px tile (`-inset-1.5 size-12`): the shader leaves room around the cube. */
    const val CANVAS_PER_TILE = 48f / 36f

    /** The pose at rest (cubeShader.ts `CUBE.rest`), row-major like cube.ts. */
    val REST = floatArrayOf(
        0.7071067811865476f, 0f, 0.7071067811865475f,
        -0.36386950759942466f, 0.8574368564965612f, 0.3638695075994247f,
        -0.6062994156679951f, -0.5145891925811263f, 0.6062994156679951f,
    )

    fun mul(a: FloatArray, b: FloatArray): FloatArray = FloatArray(9) { i ->
        val r = i / 3
        val c = i % 3
        a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c]
    }

    fun rotY(t: Float): FloatArray = floatArrayOf(cos(t), 0f, sin(t), 0f, 1f, 0f, -sin(t), 0f, cos(t))

    /** The cube turned by [angle] about its axis (cube.ts `mul(rotY(angle), CUBE.rest)`), row-major. */
    fun rotation(angle: Float): FloatArray = mul(rotY(angle), REST)

    /**
     * One frame of the turn: the angle after [dtSeconds], or null when the cube is back at rest. While [spinning] it
     * keeps turning (wrapping each turn); once not, it finishes the turn it is in, so it rests in its pose.
     */
    fun step(angle: Float, dtSeconds: Float, spinning: Boolean): Float? {
        val next = angle + SPEED * dtSeconds.coerceIn(0f, MAX_DT)
        return when {
            next < TURN -> next
            spinning -> next - TURN
            else -> null
        }
    }

    /** What tells the rail an agent is at work. */
    enum class Indicator { None, Turning, Badge }

    /** The turning is the signal where the cube can turn; where it cannot (old Android, reduced motion), the ✻. */
    fun indicator(working: Boolean, canTurn: Boolean): Indicator = when {
        !working -> Indicator.None
        canTurn -> Indicator.Turning
        else -> Indicator.Badge
    }
}

/** Whether the cube can turn here: the shader needs Android 13, and reduced motion keeps it still. */
@Composable
fun rememberCubeCanTurn(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !rememberReducedMotion()

/**
 * The cube, [turning] or still. Frames run only while it turns or finishes a turn; at rest nothing redraws, and the
 * offscreen layer keeps the last frame so the rail's other redraws do not run the shader again.
 */
@Composable
fun RailCubeMark(turning: Boolean, modifier: Modifier = Modifier) {
    val dark = decoDark()
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        // Before Android 13 there is no runtime shader: the web's cube at rest, rendered once by its own shader.
        Image(
            painterResource(if (dark) R.drawable.rail_cube_dark else R.drawable.rail_cube_light),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = modifier,
        )
        return
    }
    val angle = remember { mutableFloatStateOf(0f) }
    val spinning by rememberUpdatedState(turning)
    LaunchedEffect(turning) {
        if (!turning && angle.floatValue == 0f) return@LaunchedEffect
        var last = 0L
        while (true) {
            val now = withFrameNanos { it }
            val dt = if (last == 0L) 0f else min((now - last) / 1e9f, RailCube.MAX_DT)
            last = now
            val next = RailCube.step(angle.floatValue, dt, spinning)
            angle.floatValue = next ?: 0f
            if (next == null) break
        }
    }
    ShaderCube(angle, dark, modifier)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun ShaderCube(angle: FloatState, dark: Boolean, modifier: Modifier) {
    val shader = remember { RuntimeShader(CUBE_AGSL) }
    val paint = remember { Paint() }
    Spacer(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawBehind {
                val m = RailCube.rotation(angle.floatValue)
                shader.setFloatUniform("uRes", size.width, size.height)
                // WebGL reads cube.ts's array column by column (uniformMatrix3fv, no transpose): the same columns here.
                shader.setFloatUniform("uRot0", m[0], m[1], m[2])
                shader.setFloatUniform("uRot1", m[3], m[4], m[5])
                shader.setFloatUniform("uRot2", m[6], m[7], m[8])
                shader.setFloatUniform("uDark", if (dark) 1f else 0f)
                shader.setFloatUniform("uTime", 0f)
                paint.shader = shader
                drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
            },
    )
}

/**
 * decocms/chat web/features/home/cubeShader.ts ("Cubo sólido roxo"), in AGSL. Only the dialect changes: GLSL's
 * bottom-up gl_FragCoord is flipped from Android's top-down one, the matrix comes as three columns, and the colour is
 * returned (premultiplied, as WebGL drew it) instead of written to gl_FragColor.
 */
private const val CUBE_AGSL = """
uniform float2 uRes;
uniform float3 uRot0;
uniform float3 uRot1;
uniform float3 uRot2;
uniform float uDark;
uniform float uTime;

const float HALF = 0.56;
const float ZOOM = 0.75;
const float R = 0.195;
const float CAM = 7.827;
const float IOR = 1.47;
const float SCATTER = 2.3;
const float3 ABSORB_LOW = float3(1.15, 0.1, 5.0);
const float3 ABSORB_HIGH = float3(1.5, 1.85, 0.08);
const float BAND = 0.2;
const float3 ABSORB_SIDE = float3(0.05, 0.75, 5.2);
const float3 POUR_NORMAL = float3(0.2353, 0.9412, -0.2424);
const float3 KEY_DIR = float3(-0.3863, 0.8111, 0.4394);
const float3 STREAK = float3(-0.7926, 0.5518, 0.2589);
const int STEPS = 22;

float sdBox(float3 p, float3 b, float r) {
  float3 q = abs(p) - b + r;
  return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0) - r;
}

float3 shellNormal(float3 p) {
  float2 e = float2(0.002, 0.0);
  return normalize(float3(
    sdBox(p + e.xyy, float3(HALF), R) - sdBox(p - e.xyy, float3(HALF), R),
    sdBox(p + e.yxy, float3(HALF), R) - sdBox(p - e.yxy, float3(HALF), R),
    sdBox(p + e.yyx, float3(HALF), R) - sdBox(p - e.yyx, float3(HALF), R)));
}

float seam(float3 p) {
  return dot(p, POUR_NORMAL) + 0.03
    - 0.055 * sin(p.x * 4.6 + 0.8 + uTime * 0.11)
    - 0.04 * sin(p.z * 6.3 - p.x * 2.7 + 2.1 - uTime * 0.07);
}

float3 blend(float3 a, float3 b, float t) {
  return -log(mix(exp(-a), exp(-b), t));
}

float3 absorption(float3 p) {
  float side = (p.x + p.z) * 0.7071 + 0.05 * sin(p.y * 5.2 + 1.3 + uTime * 0.09);
  float3 low = blend(ABSORB_LOW, ABSORB_SIDE, smoothstep(-BAND - 0.14, BAND + 0.14, side));
  return blend(low, ABSORB_HIGH, smoothstep(-0.3 - BAND, 0.34 + BAND, seam(p)));
}

float lightDepth(float3 p, float3 l) {
  float3 safe = sign(l) * max(abs(l), 0.02);
  float3 d = (sign(l) * HALF - p) / safe;
  return -log(exp(-7.0 * d.x) + exp(-7.0 * d.y) + exp(-7.0 * d.z)) / 7.0;
}

half4 main(float2 fragCoord) {
  float3x3 uRot = float3x3(uRot0, uRot1, uRot2);
  float scale = uRes.y * 0.5 * ZOOM;
  float2 uv = (float2(fragCoord.x, uRes.y - fragCoord.y) - uRes * 0.5) / scale;
  float3 ro = uRot * float3(0.0, 0.0, CAM);
  float3 rd = uRot * normalize(float3(uv, -CAM));

  float t = 0.0;
  float minD = 1e9;
  bool hit = false;
  for (int i = 0; i < 72; i++) {
    float d = sdBox(ro + rd * t, float3(HALF), R);
    minD = min(minD, d);
    if (d < 0.0006) { hit = true; break; }
    t += d;
    if (t > CAM + 3.0) break;
  }
  float edge = hit ? 1.0 : 1.0 - smoothstep(0.0, 1.5 / scale, minD);
  if (edge <= 0.0) { return half4(0.0); }

  float3 rim = mix(float3(0.84, 0.82, 0.74), float3(0.42, 0.4, 0.5), uDark);
  if (!hit) { return half4(float4(rim, 1.0) * edge); }

  float3 p0 = ro + rd * t;
  float3 n = shellNormal(p0);
  float3 dir = refract(rd, n, 1.0 / IOR);
  float3 key = uRot * KEY_DIR;
  float breath = 0.5 + 0.5 * sin(uTime * 0.8);

  float len = 0.01;
  for (int i = 0; i < 28; i++) {
    float d = -sdBox(p0 + dir * len, float3(HALF), R);
    if (d < 0.001) break;
    len += d;
  }

  float3 page = mix(float3(0.94, 0.96, 0.97), float3(0.05, 0.06, 0.075), uDark);
  float3 keyCol = mix(float3(0.96, 0.94, 0.9), float3(0.34, 0.4, 0.5), uDark);
  float3 skyCol = mix(float3(0.86, 0.84, 0.9), float3(0.1, 0.13, 0.18), uDark);
  float3 coreCol = float3(1.0, 0.98, 0.9) * uDark * (2.7 + 0.7 * breath);

  float facing = mix(1.0, 0.42 + 0.58 * smoothstep(-0.3, 0.95, dot(n, key)), 1.0 - 0.6 * uDark);
  float3 through = float3(1.0);
  float3 col = float3(0.0);
  float ds = len / float(STEPS);
  for (int i = 0; i < STEPS; i++) {
    float3 p = p0 + dir * (float(i) + 0.5) * ds;
    float3 sa = absorption(p);
    float depth = max(-sdBox(p, float3(HALF), R), 0.0);
    float3 light = keyCol * facing * exp(-(sa + 0.8) * lightDepth(p, key));
    light += skyCol * exp(-(sa * 1.6 + 0.4) * depth);
    float core = length((p - float3(0.0, 0.04, 0.0)) * float3(1.0, 1.2, 1.0));
    light += coreCol * exp(-sa * core * 1.1) / (1.0 + 13.0 * core * core);
    float3 st = sa + SCATTER;
    float3 seg = exp(-st * ds);
    col += through * light * (1.0 - seg) * SCATTER / st;
    through *= seg;
  }
  col += through * page;

  float sv = clamp(-seam(p0) / dot(dir, POUR_NORMAL), 0.0, len);
  for (int i = 0; i < 2; i++) {
    float g = seam(p0 + dir * sv);
    float g2 = seam(p0 + dir * (sv + 0.01));
    sv = clamp(sv - g * 0.01 / (g2 - g + 1e-5), 0.0, len);
  }
  float3 pv = p0 + dir * sv;
  float onSeam = smoothstep(0.03, 0.0, abs(seam(pv))) * smoothstep(0.0, 0.05, sv) * smoothstep(0.0, 0.06, len - sv);
  float folds = 0.55 + 0.45 * sin(pv.x * 17.0 + 3.0 * sin(pv.z * 6.0) + uTime * 0.2) * sin(pv.z * 13.0 - 1.3);
  float slant = 1.0 / (0.55 + abs(dot(dir, POUR_NORMAL)));
  float3 veilCol = mix(float3(1.0), float3(0.75, 0.95, 0.9), uDark);
  col += veilCol * onSeam * folds * slant * exp(-(SCATTER * 0.7 + absorption(pv) * 0.6) * sv) * mix(0.085, 0.11, uDark) * (0.85 + 0.3 * breath);

  float cosi = clamp(dot(n, -rd), 0.0, 1.0);
  float fres = 0.04 + 0.96 * pow(1.0 - cosi, 5.0);
  float3 refl = reflect(rd, n) * uRot;
  float3 env = mix(rim, mix(float3(0.93, 0.97, 1.0), float3(0.5, 0.62, 0.74), uDark), smoothstep(-0.2, 0.9, refl.y) * cosi);
  col = mix(col, env, clamp(fres * 0.75, 0.0, 1.0));
  float strip = 0.8 * pow(max(dot(refl, STREAK), 0.0), 60.0) + 0.2 * pow(max(dot(refl, STREAK), 0.0), 12.0);
  float3 an = abs(n);
  strip *= mix(0.22, 1.0, smoothstep(0.0, 0.07, 1.0 - max(an.x, max(an.y, an.z))));
  col += mix(float3(1.0, 1.0, 0.96), float3(0.8, 0.95, 0.9), uDark) * strip * mix(0.95, 0.5, uDark);

  return half4(col, 1.0);
}
"""
