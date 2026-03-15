package io.github.some_example_name.render

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.physics.box2d.BodyDef
import com.badlogic.gdx.utils.Disposable
import io.github.some_example_name.sim.PhysicsWorld
import io.github.some_example_name.sim.SimulationState
import ktx.graphics.use

/**
 * Système de télémétrie et HUD (Heads-Up Display).
 *
 * Responsabilités :
 * - Dessiner les **vecteurs** vitesse linéaire (vert) et force gravitationnelle (rouge)
 *   directement dans l'espace monde (coordonnées Box2D) via [ShapeRenderer].
 * - Afficher un **overlay texte** en coordonnées écran via [SpriteBatch] :
 *   état de la simulation, compteur de pas, gravité, et télémétrie du corps sélectionné
 *   (vitesse, vélocité angulaire, énergie cinétique estimée).
 *
 * ### Vecteurs affichés par corps
 * | Vecteur       | Couleur  | Représentation                         |
 * |---------------|----------|----------------------------------------|
 * | Vitesse v     | Vert     | Flèche depuis le centre de masse       |
 * | Gravity       | Rouge    | Flèche dirigée vers le bas             |
 *
 * Pour les forces de réaction et les forces appliquées, Box2D ne les expose pas
 * directement entre les pas. On peut les approximer via `getMass() * acceleration`
 * si l'accélération est dérivée numériquement entre deux pas.
 */
class HudRenderer : Disposable {

    private val batch = SpriteBatch()
    private val font: BitmapFont = run {
        val generator = FreeTypeFontGenerator(Gdx.files.internal("Noto_Sans/static/NotoSans-Regular.ttf"))
        val param = FreeTypeFontGenerator.FreeTypeFontParameter().apply {
            size = 15
            characters = FreeTypeFontGenerator.DEFAULT_CHARS +
                "ωθΩΘαβγδεζηικλμνξπρστυφχψ" +
                "°²³¹½¼¾"                   +
                "──│┌┐└┘├┤┬┴┼"             +
                "▶◀■□●○"
        }
        val f = generator.generateFont(param)
        generator.dispose()
        f
    }
    private val shapeRenderer = ShapeRenderer()
    private val sb = StringBuilder(512)

    /** Échelle d'affichage des vecteurs vitesse (mètres affichés par m/s). */
    private val velocityScale = 0.15f

    /** Longueur fixe de la flèche de gravité (mètres). */
    private val gravityArrowLength = 1.5f

    // Vecteur temporaire réutilisable (évite les allocations par frame).
    private val tmpVec = Vector2()

    // ----------------------------------------------------------------------------------
    // Point d'entrée principal
    // ----------------------------------------------------------------------------------

    fun render(
        physicsWorld: PhysicsWorld,
        state: SimulationState,
        stepCount: Long,
        camera: OrthographicCamera,
        selectedBodyIndex: Int = 0,
        selectedBeamJoint: io.github.some_example_name.sim.BeamJoint? = null,
        flags: DebugDrawFlags = DebugDrawFlags()
    ) {
        renderVectors(physicsWorld, camera, flags)
        if (flags.showBeamJointAnalysis) {
            renderBeamJointAnalysis(selectedBeamJoint, camera)
        }
        if (flags.showOverlay) {
            renderOverlay(physicsWorld, state, stepCount, selectedBodyIndex)
        }
    }

    // ----------------------------------------------------------------------------------
    // Vecteurs dans l'espace monde
    // ----------------------------------------------------------------------------------

    private fun renderVectors(physicsWorld: PhysicsWorld, camera: OrthographicCamera, flags: DebugDrawFlags) {
        if (!flags.showVelocityVectors && !flags.showGravityVectors) return

        shapeRenderer.projectionMatrix = camera.combined
        shapeRenderer.use(ShapeRenderer.ShapeType.Line) {
            physicsWorld.bodies.forEach { body ->
                if (body.type != BodyDef.BodyType.DynamicBody) return@forEach
                val origin = body.position

                // Vecteur vitesse linéaire (vert)
                if (flags.showVelocityVectors) {
                    val vel = body.linearVelocity
                    if (vel.len2() > 0.001f) {
                        tmpVec.set(origin).add(vel.x * velocityScale, vel.y * velocityScale)
                        drawArrow(shapeRenderer, origin, tmpVec, Color.GREEN)
                    }
                }

                // Vecteur gravité (rouge) — direction normalisée × longueur fixe
                if (flags.showGravityVectors) {
                    val g = physicsWorld.gravity
                    if (g.len2() > 0.001f) {
                        val gn = tmpVec.set(g).nor().scl(gravityArrowLength)
                        val gTip = Vector2(origin).add(gn)
                        drawArrow(shapeRenderer, origin, gTip, Color.RED)
                    }
                }
            }
        }
    }

    /**
     * Dessine une flèche de [from] à [to] avec une tête triangulaire.
     */
    private fun drawArrow(sr: ShapeRenderer, from: Vector2, to: Vector2, color: Color) {
        sr.color = color
        sr.line(from, to)

        // Tête de flèche (deux petits segments)
        val dir = Vector2(to).sub(from).nor().scl(0.15f)
        val perp = Vector2(-dir.y, dir.x).scl(0.5f)
        val base = Vector2(to).sub(dir)
        sr.line(to, Vector2(base).add(perp))
        sr.line(to, Vector2(base).sub(perp))
    }

    // ----------------------------------------------------------------------------------
    // Analyseur RDM (Résistance des Matériaux)
    // ----------------------------------------------------------------------------------

    /**
     * Affiche les efforts internes (M, N, V) du joint sélectionné avec marqueur visuel.
     * 
     * Calculs selon la RDM :
     * - M (Moment fléchissant) : getReactionTorque()
     * - N (Effort Normal) : Fx·cos(θ) + Fy·sin(θ)
     * - V (Effort Tranchant) : -Fx·sin(θ) + Fy·cos(θ)
     */
    private fun renderBeamJointAnalysis(
        selectedJoint: io.github.some_example_name.sim.BeamJoint?,
        camera: OrthographicCamera
    ) {
        if (selectedJoint == null || selectedJoint.markedForDestruction) return

        val joint = selectedJoint.joint
        val anchorA = joint.anchorA
        
        // --- Marqueur visuel (cercle jaune dans l'espace monde) ---
        shapeRenderer.projectionMatrix = camera.combined
        shapeRenderer.use(ShapeRenderer.ShapeType.Line) {
            shapeRenderer.color = Color.YELLOW
            shapeRenderer.circle(anchorA.x, anchorA.y, 0.15f, 24)
        }

        // --- Calcul des efforts ---
        val timeStep = 1f / 60f
        val M = joint.getReactionTorque(1f / timeStep)
        
        val reactionForce = joint.getReactionForce(1f / timeStep)
        val Fx = reactionForce.x
        val Fy = reactionForce.y
        
        // Angle du segment (bodyA)
        val theta = joint.bodyA.angle
        val cosTheta = kotlin.math.cos(theta)
        val sinTheta = kotlin.math.sin(theta)
        
        // Projection sur les axes locaux de la poutre
        val N = Fx * cosTheta + Fy * sinTheta  // Effort normal (compression/traction)
        val V = -Fx * sinTheta + Fy * cosTheta // Effort tranchant (cisaillement)

        // --- Affichage texte flottant (coordonnées écran) ---
        val screenPos = camera.project(com.badlogic.gdx.math.Vector3(anchorA.x, anchorA.y, 0f))
        
        batch.use {
            font.color = Color.YELLOW
            val textX = screenPos.x + 10f
            val textY = screenPos.y + 30f
            
            font.draw(it, "M: ${M.fmt()} N·m", textX, textY)
            font.draw(it, "N: ${N.fmt()} N", textX, textY - 18f)
            font.draw(it, "V: ${V.fmt()} N", textX, textY - 36f)
        }
    }

    // ----------------------------------------------------------------------------------
    // Overlay texte (coordonnées écran, coin supérieur gauche)
    // ----------------------------------------------------------------------------------

    private fun renderOverlay(
        physicsWorld: PhysicsWorld,
        state: SimulationState,
        stepCount: Long,
        selectedBodyIndex: Int
    ) {
        batch.use {
            sb.clear()

            // --- État global ---
            val stateLabel = when (state) {
                SimulationState.Running      -> "▶ RUNNING"
                SimulationState.Paused       -> "‖ PAUSED  [SPACE] toggle  [→] step"
                SimulationState.SteppingOnce -> "[>] STEPPING..."
            }
            sb.appendLine(stateLabel)
            sb.append("Step #").appendLine(stepCount)
            sb.append("Bodies: ").append(physicsWorld.bodies.size)
            sb.append("  Joints: ").appendLine(physicsWorld.joints.size)
            sb.append("Gravity: (")
            sb.append(physicsWorld.gravity.x.fmt()).append(", ")
            sb.append(physicsWorld.gravity.y.fmt()).appendLine(") m/s²")
            sb.appendLine()

            // --- Télémétrie du corps sélectionné ---
            val body = physicsWorld.bodies.getOrNull(selectedBodyIndex)
            if (body != null) {
                val id = body.userData as? String ?: "?"
                sb.appendLine("── Body [$selectedBodyIndex] id:${id.take(8)}… ──")
                sb.append("Position : (").append(body.position.x.fmt()).append(", ")
                    .append(body.position.y.fmt()).appendLine(")")
                sb.append("Velocity  v : (").append(body.linearVelocity.x.fmt()).append(", ")
                    .append(body.linearVelocity.y.fmt()).append(")  |v|=")
                    .append(body.linearVelocity.len().fmt()).appendLine(" m/s")
                sb.append("Angular  ω : ").append(body.angularVelocity.fmt()).appendLine(" rad/s")
                sb.append("Angle    θ : ").append(Math.toDegrees(body.angle.toDouble()).toFloat().fmt())
                    .appendLine(" °")
                val ke = 0.5f * body.mass * body.linearVelocity.len2() +
                        0.5f * body.inertia * body.angularVelocity * body.angularVelocity
                sb.append("KE         : ").append(ke.fmt()).appendLine(" J")
                sb.append("Mass       : ").append(body.mass.fmt()).appendLine(" kg")
                sb.appendLine("[TAB] next body")
            } else {
                sb.appendLine("No dynamic body in scene.")
            }

            font.color = Color.WHITE
            font.draw(it, sb, 10f, Gdx.graphics.height - 10f)
        }
    }

    private fun Float.fmt() = "%.3f".format(this)

    // ----------------------------------------------------------------------------------
    // Cycle de vie
    // ----------------------------------------------------------------------------------

    override fun dispose() {
        batch.dispose()
        font.dispose()
        shapeRenderer.dispose()
    }
}
