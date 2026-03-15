package io.github.some_example_name.screen

import com.badlogic.gdx.Input
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.math.Vector2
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
 * Le comportement dépend du [toolMode] courant :
 *
 * ### [ToolMode.DRAG_BODY] (défaut)
 * - **Clic gauche sur un DynamicBody** → crée un [MouseJoint] entre [groundBody] et le corps.
 * - **Glisser** → met à jour la cible du joint (le corps "suit" le curseur).
 * - **Relâcher** → détruit le joint, le corps conserve sa vélocité (effet "lancer").
 *
 * ### [ToolMode.DRAW_BEAM]
 * - **Clic gauche** → enregistre le point de départ [beamStartPoint].
 * - **Glisser** → met à jour le point d'arrivée temporaire [beamEndPoint] (prévisualisation).
 * - **Relâcher** → déclenche le callback [onBeamDrawn] avec les deux vecteurs.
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

    // ---- Mode d'outil ----
    var toolMode: ToolMode = ToolMode.DRAG_BODY

    // ---- État DRAG_BODY ----
    private var mouseJoint: MouseJoint? = null

    /** Vecteur temporaire réutilisé pour la projection (évite les allocations). */
    private val tmpVec = Vector3()

    /** Fixture trouvée par le QueryAABB et validée par testPoint. */
    private var hitFixture: Fixture? = null

    /** Rayon de la zone de recherche autour du clic (en mètres Box2D). */
    private val queryRadius = 0.1f

    // ---- État DRAW_BEAM ----
    /** Point de départ du tracé de poutre (coordonnées monde). */
    val beamStartPoint = Vector2()

    /** Point d'arrivée courant du tracé (coordonnées monde). */
    val beamEndPoint = Vector2()

    /** Indique qu'un tracé de poutre est en cours (entre touchDown et touchUp). */
    var isDrawingBeam = false
        private set

    /** Callback déclenché au relâchement du clic en mode DRAW_BEAM. */
    var onBeamDrawn: ((start: Vector2, end: Vector2) -> Unit)? = null

    /** Callback déclenché au clic en mode SPAWN_BOX avec la position monde. */
    var onBoxSpawned: ((position: Vector2) -> Unit)? = null

    // ---- État DRAW_GRID ----
    /** Point de départ du tracé de grille (coordonnées monde). */
    val gridStartPoint = Vector2()

    /** Point d'arrivée courant du tracé de grille (coordonnées monde). */
    val gridEndPoint = Vector2()

    /** Indique qu'un tracé de grille est en cours (entre touchDown et touchUp). */
    var isDrawingGrid = false
        private set

    /** Callback déclenché au relâchement du clic en mode DRAW_GRID. */
    var onGridDrawn: ((start: Vector2, end: Vector2) -> Unit)? = null

    // ---- État DELETE_AREA ----
    /** Point de départ du rectangle de suppression (coordonnées monde). */
    val deleteStartPoint = Vector2()

    /** Point d'arrivée courant du rectangle de suppression (coordonnées monde). */
    val deleteEndPoint = Vector2()

    /** Indique qu'un tracé de suppression est en cours (entre touchDown et touchUp). */
    var isDeletingArea = false
        private set

    /** Callback déclenché au relâchement du clic en mode DELETE_AREA. */
    var onAreaDeleted: ((start: Vector2, end: Vector2) -> Unit)? = null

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

        return when (toolMode) {
            ToolMode.DRAG_BODY -> touchDownDragBody(screenX, screenY)
            ToolMode.DRAW_BEAM -> touchDownDrawBeam(screenX, screenY)
            ToolMode.SPAWN_BOX -> touchDownSpawnBox(screenX, screenY)
            ToolMode.DRAW_GRID -> touchDownDrawGrid(screenX, screenY)
            ToolMode.DELETE_AREA -> touchDownDeleteArea(screenX, screenY)
        }
    }

    override fun touchDragged(screenX: Int, screenY: Int, pointer: Int): Boolean {
        if (pointer != 0) return false

        return when (toolMode) {
            ToolMode.DRAG_BODY -> touchDraggedDragBody(screenX, screenY)
            ToolMode.DRAW_BEAM -> touchDraggedDrawBeam(screenX, screenY)
            ToolMode.SPAWN_BOX -> false
            ToolMode.DRAW_GRID -> touchDraggedDrawGrid(screenX, screenY)
            ToolMode.DELETE_AREA -> touchDraggedDeleteArea(screenX, screenY)
        }
    }

    override fun touchUp(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
        if (pointer != 0 || button != Input.Buttons.LEFT) return false

        return when (toolMode) {
            ToolMode.DRAG_BODY -> touchUpDragBody()
            ToolMode.DRAW_BEAM -> touchUpDrawBeam()
            ToolMode.SPAWN_BOX -> false
            ToolMode.DRAW_GRID -> touchUpDrawGrid()
            ToolMode.DELETE_AREA -> touchUpDeleteArea()
        }
    }

    // ----------------------------------------------------------------------------------
    // DRAG_BODY — comportement original (MouseJoint)
    // ----------------------------------------------------------------------------------

    private fun touchDownDragBody(screenX: Int, screenY: Int): Boolean {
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
        return true
    }

    private fun touchDraggedDragBody(screenX: Int, screenY: Int): Boolean {
        val joint = mouseJoint ?: return false

        tmpVec.set(screenX.toFloat(), screenY.toFloat(), 0f)
        camera.unproject(tmpVec)
        joint.target = joint.target.set(tmpVec.x, tmpVec.y)
        return true
    }

    private fun touchUpDragBody(): Boolean {
        val joint = mouseJoint ?: return false

        world.destroyJoint(joint)
        mouseJoint = null
        hitFixture = null
        return true
    }

    // ----------------------------------------------------------------------------------
    // DRAW_BEAM — tracé de poutre par clic & glisse
    // ----------------------------------------------------------------------------------

    private fun touchDownDrawBeam(screenX: Int, screenY: Int): Boolean {
        tmpVec.set(screenX.toFloat(), screenY.toFloat(), 0f)
        camera.unproject(tmpVec)

        beamStartPoint.set(tmpVec.x, tmpVec.y)
        beamEndPoint.set(tmpVec.x, tmpVec.y)
        isDrawingBeam = true
        return true
    }

    private fun touchDraggedDrawBeam(screenX: Int, screenY: Int): Boolean {
        if (!isDrawingBeam) return false

        tmpVec.set(screenX.toFloat(), screenY.toFloat(), 0f)
        camera.unproject(tmpVec)
        beamEndPoint.set(tmpVec.x, tmpVec.y)
        return true
    }

    private fun touchUpDrawBeam(): Boolean {
        if (!isDrawingBeam) return false

        isDrawingBeam = false

        // Ignorer les tracés de longueur nulle
        if (beamStartPoint.dst2(beamEndPoint) < 0.01f) return true

        onBeamDrawn?.invoke(beamStartPoint.cpy(), beamEndPoint.cpy())
        return true
    }

    // ----------------------------------------------------------------------------------
    // SPAWN_BOX — placement de boîte au clic
    // ----------------------------------------------------------------------------------

    private fun touchDownSpawnBox(screenX: Int, screenY: Int): Boolean {
        tmpVec.set(screenX.toFloat(), screenY.toFloat(), 0f)
        camera.unproject(tmpVec)
        onBoxSpawned?.invoke(Vector2(tmpVec.x, tmpVec.y))
        return true
    }

    // ----------------------------------------------------------------------------------
    // DRAW_GRID — tracé de grille destructible par clic & glisse
    // ----------------------------------------------------------------------------------

    private fun touchDownDrawGrid(screenX: Int, screenY: Int): Boolean {
        tmpVec.set(screenX.toFloat(), screenY.toFloat(), 0f)
        camera.unproject(tmpVec)

        gridStartPoint.set(tmpVec.x, tmpVec.y)
        gridEndPoint.set(tmpVec.x, tmpVec.y)
        isDrawingGrid = true
        return true
    }

    private fun touchDraggedDrawGrid(screenX: Int, screenY: Int): Boolean {
        if (!isDrawingGrid) return false

        tmpVec.set(screenX.toFloat(), screenY.toFloat(), 0f)
        camera.unproject(tmpVec)
        gridEndPoint.set(tmpVec.x, tmpVec.y)
        return true
    }

    private fun touchUpDrawGrid(): Boolean {
        if (!isDrawingGrid) return false

        isDrawingGrid = false

        // Ignorer les tracés de taille nulle
        if (gridStartPoint.dst2(gridEndPoint) < 0.01f) return true

        onGridDrawn?.invoke(gridStartPoint.cpy(), gridEndPoint.cpy())
        return true
    }

    // ----------------------------------------------------------------------------------
    // DELETE_AREA — suppression de corps par rectangle de sélection
    // ----------------------------------------------------------------------------------

    private fun touchDownDeleteArea(screenX: Int, screenY: Int): Boolean {
        tmpVec.set(screenX.toFloat(), screenY.toFloat(), 0f)
        camera.unproject(tmpVec)

        deleteStartPoint.set(tmpVec.x, tmpVec.y)
        deleteEndPoint.set(tmpVec.x, tmpVec.y)
        isDeletingArea = true
        return true
    }

    private fun touchDraggedDeleteArea(screenX: Int, screenY: Int): Boolean {
        if (!isDeletingArea) return false

        tmpVec.set(screenX.toFloat(), screenY.toFloat(), 0f)
        camera.unproject(tmpVec)
        deleteEndPoint.set(tmpVec.x, tmpVec.y)
        return true
    }

    private fun touchUpDeleteArea(): Boolean {
        if (!isDeletingArea) return false

        isDeletingArea = false

        // Ignorer les tracés de taille nulle
        if (deleteStartPoint.dst2(deleteEndPoint) < 0.01f) return true

        onAreaDeleted?.invoke(deleteStartPoint.cpy(), deleteEndPoint.cpy())
        return true
    }
}
