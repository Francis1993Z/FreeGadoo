package io.github.some_example_name.sim

import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.physics.box2d.Body
import com.badlogic.gdx.physics.box2d.BodyDef
import com.badlogic.gdx.physics.box2d.Joint
import com.badlogic.gdx.physics.box2d.World
import com.badlogic.gdx.utils.Disposable
import ktx.box2d.body
import ktx.box2d.createWorld

/**
 * Couche d'abstraction autour du [World] Box2D.
 *
 * Responsabilités :
 * - Posséder le [World] et en contrôler le cycle de vie.
 * - Maintenir les listes de [bodies] et [joints] pour la sérialisation et le rendu.
 * - Exposer [gravity] comme propriété Kotlin mutable.
 * - Fournir [step] pour découpler la logique de pas de temps de l'écran principal.
 */
class PhysicsWorld(
    gravity: Vector2 = Vector2(0f, -9.81f),
    doSleep: Boolean = true
) : Disposable {

    val world: World = createWorld(gravity, doSleep)

    /**
     * Corps statique vide, utilisé comme [bodyA] de tout [com.badlogic.gdx.physics.box2d.joints.MouseJoint].
     * Il n'a pas de fixture et n'interagit pas avec la simulation — il sert uniquement d'ancre.
     */
    val groundBody: Body = world.body { type = BodyDef.BodyType.StaticBody }

    /** Liste des corps actifs — synchronisée par [BodyFactory] et [clear]. */
    val bodies: MutableList<Body> = mutableListOf()

    /** Liste des liaisons actives — synchronisée par [JointFactory] et [clear]. */
    val joints: MutableList<Joint> = mutableListOf()

    /**
     * Liaisons matériau entre segments de poutres.
     * Gérées séparément de [joints] car leur cycle de vie inclut
     * la destruction/recréation lors de la plasticité et n'est pas sérialisable directement.
     */
    val beamJoints: MutableList<BeamJoint> = mutableListOf()

    var gravity: Vector2
        get() = world.gravity
        set(value) { world.gravity = value }

    /**
     * Avance le monde Box2D d'un pas fixe.
     *
     * @param timeStep  Durée du pas en secondes (typiquement 1/60).
     * @param velIter   Itérations du solveur de vitesse (recommandé : 6–8).
     * @param posIter   Itérations du solveur de position (recommandé : 2–3).
     */
    fun step(
        timeStep: Float,
        velIter: Int = 6,
        posIter: Int = 2
    ) = world.step(timeStep, velIter, posIter)

    /**
     * Détruit toutes les liaisons puis tous les corps, et vide les listes.
     * Appeler avant de charger une nouvelle scène.
     */
    fun clear() {
        beamJoints.forEach { world.destroyJoint(it.joint) }
        beamJoints.clear()
        joints.forEach { world.destroyJoint(it) }
        joints.clear()
        bodies.forEach { world.destroyBody(it) }
        bodies.clear()
    }

    override fun dispose() {
        clear()
        world.dispose()
    }
}
