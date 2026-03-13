package io.github.some_example_name.screen

import com.badlogic.gdx.Input
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.math.Vector3
import com.badlogic.gdx.physics.box2d.Body
import com.badlogic.gdx.physics.box2d.BodyDef
import com.badlogic.gdx.physics.box2d.Fixture
import com.badlogic.gdx.physics.box2d.QueryCallback
import com.badlogic.gdx.physics.box2d.World
import com.badlogic.gdx.physics.box2d.joints.MouseJoint
import com.badlogic.gdx.physics.box2d.joints.MouseJointDef
import ktx.app.KtxInputAdapter

/**
 * Gère l'interaction souris avec les corps physiques Box2D via un [MouseJoint].
 *
 * ## Protocole
 * - **Clic gauche sur un DynamicBody** → crée un [MouseJoint] entre [groundBody] et le corps.
 * - **Glisser** → met à jour la cible du joint (le corps "suit" le curseur).
 * - **Relâcher** → détruit le joint, le corps conserve sa vélocité (effet "lancer").
 *
 * ## Multitouch
 * Seul le premier pointeur (`pointer == 0`) est géré.
 * Les événements des autres doigts sont ignorés pour éviter les conflits.
 *
 * ## Thread safety
 * Les appels à [World.createJoint] et [World.destroyJoint] ont lieu depuis le thread
 * de rendu libGDX, entre deux steps Box2D — c'est sûr par conception.
 */
class MouseInteractionHandler(
    private val world: World,
    private val groundBody: Body,
    private val camera: OrthographicCamera
) : KtxInputAdapter {

    private var mouseJoint: MouseJoint? = null

    /** Vecteur temporaire réutilisé pour la projection (évite les allocations). */
    private val tmpVec = Vector3()

    /** Fixture trouvée par le QueryAABB et validée par testPoint. */
    private var hitFixture: Fixture? = null

    /** Rayon de la zone de recherche autour du clic (en mètres Box2D). */
    private val queryRadius = 0.1f

    // ----------------------------------------------------------------------------------
    // Callback QueryAABB — appelé pour chaque fixture dans la bounding box
    // ----------------------------------------------------------------------------------

    private val queryCallback = QueryCallback { fixture ->
        val wx = tmpVec.x
        val wy = tmpVec.y

        // Filtrer les corps non-dynamiques (sol, etc.)
        if (fixture.body.type != BodyDef.BodyType.DynamicBody) return@QueryCallback true

        // Vérifier que le point exact est à l'intérieur de la forme
        if (fixture.testPoint(wx, wy)) {
            hitFixture = fixture
            return@QueryCallback false  // Arrêter la recherche dès le premier hit
        }
        true // Continuer vers la prochaine fixture
    }

    // ----------------------------------------------------------------------------------
    // KtxInputAdapter
    // ----------------------------------------------------------------------------------

    override fun touchDown(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
        if (pointer != 0 || button != Input.Buttons.LEFT) return false
        if (mouseJoint != null) return false  // Un joint est déjà actif

        // Projection écran → monde
        tmpVec.set(screenX.toFloat(), screenY.toFloat(), 0f)
        camera.unproject(tmpVec)
        val wx = tmpVec.x
        val wy = tmpVec.y

        // Recherche de fixture dans un carré autour du clic
        hitFixture = null
        world.QueryAABB(
            queryCallback,
            wx - queryRadius, wy - queryRadius,
            wx + queryRadius, wy + queryRadius
        )

        val fixture = hitFixture ?: return false
        val body = fixture.body

        // Réveiller le corps si endormi
        body.isAwake = true

        // Créer le MouseJoint
        val def = MouseJointDef().apply {
            bodyA = groundBody
            bodyB = body
            target.set(wx, wy)
            // maxForce proportionnel à la masse pour soulever tous les objets
            maxForce = 1000f * body.mass
            frequencyHz = 5f
            dampingRatio = 0.7f
            collideConnected = true
        }
        mouseJoint = world.createJoint(def) as MouseJoint
        return true  // Événement consommé (le pan caméra ne sera pas déclenché)
    }

    override fun touchDragged(screenX: Int, screenY: Int, pointer: Int): Boolean {
        val joint = mouseJoint ?: return false
        if (pointer != 0) return false

        tmpVec.set(screenX.toFloat(), screenY.toFloat(), 0f)
        camera.unproject(tmpVec)
        joint.target = joint.target.set(tmpVec.x, tmpVec.y)
        return true
    }

    override fun touchUp(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
        if (pointer != 0 || button != Input.Buttons.LEFT) return false
        val joint = mouseJoint ?: return false

        world.destroyJoint(joint)
        mouseJoint = null
        hitFixture = null
        return true
    }
}
