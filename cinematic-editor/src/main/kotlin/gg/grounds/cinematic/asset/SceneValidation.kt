package gg.grounds.cinematic.asset

import gg.grounds.cinematic.scene.SceneDocument
import gg.grounds.cinematic.validation.SCENE_BYTE_LIMIT
import gg.grounds.cinematic.validation.SceneError
import gg.grounds.cinematic.validation.SceneFault
import gg.grounds.cinematic.validation.SceneProblem
import gg.grounds.cinematic.validation.assetId

/**
 * Inspect a compiled document without acquiring resources. Return null on success. Report missing
 * host features with [SceneError.MISSING_CAPABILITY]. Unexpected exceptions propagate.
 */
public fun interface SceneCheck {
    /** Check a track or inspect a host capability snapshot. */
    public fun check(scene: SceneDocument): SceneProblem?
}

/**
 * Outcome of loading, validating or saving one asset. Exactly one of [document] and [problem] is
 * set.
 *
 * @property assetId Requested identifier, even when invalid.
 * @property document Validated scene available on success.
 * @property problem First failure, if any.
 */
public class SceneResult
private constructor(
    public val assetId: String,
    public val document: SceneDocument?,
    public val problem: SceneProblem?,
) {
    internal constructor(scene: SceneDocument) : this(scene.id, scene, null)

    internal constructor(id: String, problem: SceneProblem) : this(id, null, problem)
}

/**
 * Shared preflight for editors, bundle validation and playback. Runs [checks] in order after the
 * built-in format, timing and reference checks. Supply pure checks and no live actor handles.
 */
public class SceneValidator(vararg checks: SceneCheck) {
    private val checks = checks.toList()

    /**
     * Validate UTF-8 scene text for [id]. No check is invoked for malformed input or a mismatched
     * ID.
     */
    public fun validate(id: String, source: String): SceneResult {
        if (!assetId.matches(id))
            return SceneResult(id, SceneProblem(SceneError.INVALID_ID, "$.id"))
        val scene =
            try {
                SceneDocument.fromJson(source)
            } catch (error: SceneFault) {
                return SceneResult(id, error.problem)
            } catch (_: IllegalArgumentException) {
                return SceneResult(id, SceneProblem(SceneError.MALFORMED, "$"))
            }
        if (scene.id != id) return SceneResult(id, SceneProblem(SceneError.INVALID_ID, "$.id"))
        for (check in checks) check.check(scene)?.let {
            return SceneResult(id, it)
        }
        return SceneResult(scene)
    }

    /** Format limits shared with the file store. */
    public companion object {
        /** Maximum encoded document length in bytes, inclusive. */
        public const val MAX_BYTES: Int = SCENE_BYTE_LIMIT
    }
}
