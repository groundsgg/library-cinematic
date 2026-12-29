package gg.grounds.cinematic.editor

/** Stable identifiers for localized diagnostics. Persist names, never ordinals. */
public enum class SceneError {
    /** Invalid JSON or a value outside the document schema. */
    MALFORMED,
    /** No reader exists for the declared scene version. */
    UNSUPPORTED_VERSION,
    /** Invalid asset identifier or mismatch with the requested ID. */
    INVALID_ID,
    /** Repeated path, actor or object key. */
    DUPLICATE_ID,
    /** A local reference cannot be resolved. */
    UNKNOWN_REFERENCE,
    /** Invalid duration, order or placement on the timeline. */
    INVALID_TIME,
    /** A numeric token exceeds the finite double range. */
    NON_FINITE,
    /** Encoded document exceeds the byte limit. */
    TOO_LARGE,
    /** A required feature or resource is unavailable on this host. */
    MISSING_CAPABILITY,
    /** A symbolic link or special file prevents safe access. */
    UNSAFE_FILE,
    /** The requested scene does not exist. */
    NOT_FOUND,
    /** The filesystem could not complete the operation. */
    IO_ERROR,
}

/**
 * First diagnostic in validation order.
 *
 * @property code Machine-readable category.
 * @property path JSON field path starting at $. Array indices are zero-based. File errors use $.
 */
public data class SceneProblem(val code: SceneError, val path: String)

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

internal class SceneFault(val problem: SceneProblem, message: String) :
    IllegalArgumentException(message)

@JvmSynthetic
internal fun failScene(
    code: SceneError,
    path: String,
    message: String = "$code at $path",
): Nothing = throw SceneFault(SceneProblem(code, path), message)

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
        public const val MAX_BYTES: Int = 256 * 1024
    }
}
