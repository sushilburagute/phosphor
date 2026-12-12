package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import dev.sush.phosphor.model.Scene

/** Optional light passes. The complete scene is always drawn before touching a driver shader. */
internal class SceneShaders {
    private var gpu: HardwarePass? = null
    private var unavailable = false

    fun draw(canvas: Canvas, f: Frame, scene: Scene) {
        if (Build.VERSION.SDK_INT < 33 || !canvas.isHardwareAccelerated || unavailable) return
        try {
            val pass = gpu ?: HardwarePass().also { gpu = it }
            pass.draw(canvas, f, scene)
        } catch (_: RuntimeException) {
            unavailable = true
            release()
        }
    }

    fun release() { gpu = null }
}

@RequiresApi(33)
private class HardwarePass {
    private val paint = Paint()
    private val shaders = mutableMapOf<Scene, RuntimeShader>()
    fun draw(canvas: Canvas, f: Frame, scene: Scene) {
        val shader = shaders.getOrPut(scene) { RuntimeShader(shaderSource(scene)) }
        shader.setFloatUniform("clock", f.t * f.amount)
        shader.setFloatUniform("height", f.h)
        shader.setColorUniform("accent", if (scene == Scene.SOLSTICE) f.c2 else f.c1)
        if (scene == Scene.SOLSTICE) shader.setFloatUniform("sun", f.sunX, f.sunY)
        if (scene == Scene.STARFALL) shader.setFloatUniform("camera", f.shiftX(1f), f.shiftY(1f))
        paint.shader = shader
        paint.alpha = (255 * f.reveal).toInt()
        canvas.drawRect(0f, 0f, 1000f, f.h, paint)
    }
}

internal fun shaderSource(scene: Scene): String {
    val pass = when (scene) {
        Scene.STARFALL -> """
            uniform float2 camera;
            float stars(float2 p, float z) {
                float2 grid = (p - camera * z) * (1.32 - z * 0.66) / 82.0;
                float2 cell = floor(grid);
                float2 center = 0.18 + 0.64 * fract(sin(float2(dot(cell,float2(42.1,7.7)),
                    dot(cell,float2(3.8,91.2)))) * 435.6);
                float d = length(fract(grid) - center);
                return (1.0 - smoothstep(0.0, 0.038, d)) * sin(z * 3.14159);
            }
            float pass(float2 p) {
                float2 q = p - float2(480.0, height * 0.46);
                float z = fract(clock * 0.06);
                return (stars(q, z) + stars(q, fract(z + 0.5))) * (1.0 - smoothstep(0.6,0.7,p.y/height));
            }
        """
        Scene.SOLSTICE -> """
            uniform float2 sun;
            float pass(float2 p) {
                float2 ray = (sun - p) / height;
                float a = atan(ray.x, max(ray.y, 0.0001));
                float folds = sin(28.0 * a + clock * 0.33) + 0.65 * sin(57.0 * a - clock * 0.22);
                return smoothstep(0.0, 0.08, ray.y) * 0.14 * smoothstep(-0.4, 1.6, folds)
                    * (1.0 - smoothstep(0.1, 0.55, length(ray)));
            }
        """
        Scene.BASALT -> """
            float pass(float2 p) {
                float2 q = p * float2(0.024,0.038);
                float ridge = sin(q.x + sin(q.y)) + 0.45 * sin(2.7*q.y + 0.4*q.x);
                float3 normal = normalize(float3(cos(q.x + sin(q.y)), cos(2.7*q.y + 0.4*q.x), 1.0));
                float3 light = normalize(float3(sin(clock * 0.37), -0.65, 1.0));
                float glint = pow(max(dot(normal, light), 0.0), 28.0);
                return glint * smoothstep(-0.4,1.1,ridge) * 0.18 * sin(3.14159 * p.y / height);
            }
        """
        else -> error("No shader for $scene")
    }
    return """
        uniform float clock;
        uniform float height;
        layout(color) uniform half4 accent;
        $pass
        half4 main(float2 p) {
            half opacity = half(clamp(pass(p), 0.0, 1.0));
            return half4(accent.rgb * opacity, opacity);
        }
    """
}
