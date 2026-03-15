package io.github.some_example_name.telemetry

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.files.FileHandle
import com.badlogic.gdx.physics.box2d.BodyDef
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.JsonWriter
import io.github.some_example_name.sim.BeamJoint
import io.github.some_example_name.sim.PhysicsWorld
import java.io.StringWriter

/**
 * Système de télémétrie pour la simulation physique.
 *
 * **Inactif par défaut.** L'enregistrement démarre via [start] et s'arrête
 * via [stop]. Un nouveau fichier NDJSON est créé à chaque appel à [start].
 *
 * Capture des "photographies" (snapshots) de l'état complet du monde Box2D
 * à une fréquence configurable et les écrit au format **NDJSON**
 * (Newline Delimited JSON) dans un fichier texte.
 *
 * Chaque ligne du fichier représente un instant précis :
 * ```json
 * {"time":0.5,"stepCount":30,"bodies":[...],"joints":[...],"beamJoints":[...]}
 * ```
 *
 * ## Format de sortie
 * Les fichiers sont créés dans `telemetry/sim_<timestamp>.ndjson`
 * (répertoire `assets/telemetry/` en développement).
 *
 * @param logFrequencyHz Fréquence d'échantillonnage (Hz). Par défaut 10 = 10 snapshots/seconde.
 */
class TelemetryLogger(
    private val logFrequencyHz: Float = 10f
) : Disposable {

    /** Intervalle minimum entre deux snapshots (secondes). */
    private val logInterval: Float = if (logFrequencyHz > 0f) 1f / logFrequencyHz else Float.MAX_VALUE

    /** Temps simulé accumulé depuis le dernier snapshot. */
    private var timeSinceLastLog: Float = 0f

    /** Temps simulé total écoulé depuis le début du logging. */
    private var simulationTime: Float = 0f

    /** Fichier de sortie NDJSON courant (null si pas en cours d'enregistrement). */
    private var fileHandle: FileHandle? = null

    /** Indique si un enregistrement est en cours. */
    var isRecording: Boolean = false
        private set

    /** Chemin du dernier fichier créé (pour affichage UI). */
    var lastFilePath: String = ""
        private set

    // ----------------------------------------------------------------------------------
    // API publique
    // ----------------------------------------------------------------------------------

    /**
     * Démarre un nouvel enregistrement. Crée un nouveau fichier NDJSON
     * avec un timestamp unique. Si un enregistrement est déjà en cours, il est
     * d'abord arrêté.
     */
    fun start() {
        if (isRecording) stop()

        val timestamp = System.currentTimeMillis()
        fileHandle = Gdx.files.local("telemetry/sim_$timestamp.ndjson").also {
            it.parent().mkdirs()
        }
        lastFilePath = fileHandle!!.path()
        simulationTime = 0f
        timeSinceLastLog = 0f
        isRecording = true
        Gdx.app?.log("TelemetryLogger", "\u25cf REC → $lastFilePath @ ${logFrequencyHz} Hz")
    }

    /**
     * Arrête l'enregistrement en cours. Les appels à [tick] seront ignorés
     * jusqu'au prochain [start].
     */
    fun stop() {
        if (!isRecording) return
        isRecording = false
        Gdx.app?.log("TelemetryLogger", "\u25a0 STOP → $lastFilePath")
        fileHandle = null
    }

    /**
     * Appelé après chaque `world.step()`. Accumule le temps et déclenche
     * un snapshot si l'intervalle est atteint.
     * Ne fait rien si [isRecording] est `false`.
     */
    fun tick(physicsWorld: PhysicsWorld, stepCount: Long, timeStep: Float) {
        if (!isRecording) return

        simulationTime += timeStep
        timeSinceLastLog += timeStep

        if (timeSinceLastLog >= logInterval) {
            timeSinceLastLog -= logInterval
            writeSnapshot(physicsWorld, stepCount)
        }
    }

    /**
     * Réinitialise le timer interne (à appeler lors d'un clearScene par exemple).
     * Arrête aussi l'enregistrement en cours.
     */
    fun reset() {
        stop()
        simulationTime = 0f
        timeSinceLastLog = 0f
    }

    override fun dispose() {
        stop()
    }

    // ----------------------------------------------------------------------------------
    // Écriture NDJSON
    // ----------------------------------------------------------------------------------

    /**
     * Sérialise un snapshot complet du monde physique en une seule ligne JSON
     * et l'ajoute au fichier NDJSON.
     *
     * Utilise [JsonWriter] de libGDX (pas de dépendance externe).
     * L'inverse du timestep (`inv_dt`) est utilisé pour lire les forces de réaction
     * Box2D, conformément à l'API `Joint.getReactionForce(inv_dt)`.
     */
    private fun writeSnapshot(physicsWorld: PhysicsWorld, stepCount: Long) {
        val sw = StringWriter(4096)
        val json = JsonWriter(sw).apply { setOutputType(JsonWriter.OutputType.json) }
        val invDt = 60f // 1 / FIXED_STEP

        json.`object`()

        // ── Métadonnées ──
        json.set("time", simulationTime)
        json.set("stepCount", stepCount)

        // ── Bodies ──
        json.array("bodies")
        for (body in physicsWorld.bodies) {
            json.`object`()
            json.set("id", (body.userData as? String) ?: "?")
            json.set("type", when (body.type) {
                BodyDef.BodyType.StaticBody    -> "static"
                BodyDef.BodyType.DynamicBody   -> "dynamic"
                BodyDef.BodyType.KinematicBody -> "kinematic"
                else -> "unknown"
            })
            json.set("mass", body.mass)
            json.array("position").value(body.position.x).value(body.position.y).pop()
            json.set("angle", body.angle)
            json.array("velocity").value(body.linearVelocity.x).value(body.linearVelocity.y).pop()
            json.set("omega", body.angularVelocity)
            json.pop() // body object
        }
        json.pop() // bodies array

        // ── Joints classiques ──
        json.array("joints")
        for (joint in physicsWorld.joints) {
            json.`object`()
            json.set("bodyA_id", (joint.bodyA.userData as? String) ?: "?")
            json.set("bodyB_id", (joint.bodyB.userData as? String) ?: "?")
            val rf = joint.getReactionForce(invDt)
            json.array("reactionForce").value(rf.x).value(rf.y).pop()
            json.set("reactionTorque", joint.getReactionTorque(invDt))
            json.pop() // joint object
        }
        json.pop() // joints array

        // ── BeamJoints (RDM) ──
        json.array("beamJoints")
        for (bj in physicsWorld.beamJoints) {
            if (bj.markedForDestruction) continue
            json.`object`()
            json.set("bodyA_id", (bj.joint.bodyA.userData as? String) ?: "?")
            json.set("bodyB_id", (bj.joint.bodyB.userData as? String) ?: "?")
            val rf = bj.joint.getReactionForce(invDt)
            json.array("reactionForce").value(rf.x).value(rf.y).pop()
            json.set("reactionTorque", bj.joint.getReactionTorque(invDt))
            json.set("material", bj.material::class.simpleName)
            json.set("plasticAngle", bj.plasticAngle)
            json.set("markedForDestruction", bj.markedForDestruction)
            json.set("yieldTorque", bj.yieldTorque)
            json.set("ultimateTorque", bj.ultimateTorque)
            json.pop() // beamJoint object
        }
        json.pop() // beamJoints array

        json.pop() // root object
        json.close()

        // Écriture atomique en append
        fileHandle?.writeString(sw.toString() + "\n", true)
    }

    // ----------------------------------------------------------------------------------
    // Helpers JsonWriter
    // ----------------------------------------------------------------------------------

    /** Écrit une paire clé-valeur Float. */
    private fun JsonWriter.set(name: String, value: Float): JsonWriter = name(name).value(value)

    /** Écrit une paire clé-valeur Long. */
    private fun JsonWriter.set(name: String, value: Long): JsonWriter = name(name).value(value)

    /** Écrit une paire clé-valeur String. */
    private fun JsonWriter.set(name: String, value: String): JsonWriter = name(name).value(value)

    /** Écrit une paire clé-valeur Boolean. */
    private fun JsonWriter.set(name: String, value: Boolean): JsonWriter = name(name).value(value)

    /** Ouvre un tableau JSON nommé. */
    private fun JsonWriter.array(name: String): JsonWriter = name(name).array()
}
