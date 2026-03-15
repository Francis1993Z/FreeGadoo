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
     * @param velIter   Itérations du solveur de vitesse (défaut : 20 pour rigidité des chaînes de WeldJoint).
     * @param posIter   Itérations du solveur de position (défaut : 10 pour éviter le ghosting sous forte pression).
     */
    fun step(
        timeStep: Float,
        velIter: Int = 20,
        posIter: Int = 10
    ) = world.step(timeStep, velIter, posIter)

    /**
     * Supprime tous les corps dynamiques situés dans le rectangle défini par [p1] et [p2].
     *
     * Le [groundBody] est toujours exclu de la suppression.
     *
     * ## Bug corrigé — Dangling Pointers sur les BeamJoints
     *
     * Lorsqu'on appelle [World.destroyBody], Box2D (côté C++) détruit automatiquement
     * tous les joints attachés au corps. Cependant, nos listes Kotlin ([beamJoints],
     * [joints]) conservent des références vers des objets dont le pointeur natif JNI
     * est mort, ce qui provoque un **Segfault** lors de tout accès ultérieur
     * (ex: `joint.bodyA`, `joint.getReactionTorque()`).
     *
     * ### Solution en 3 temps :
     *
     * 1. **Purge des `markedForDestruction`** — Le système de contraintes
     *    ([checkBeamStress][io.github.some_example_name.screen.SimulationScreen])
     *    peut avoir marqué certains `BeamJoint` pour destruction (joint natif déjà
     *    détruit par `destroyJoint`). On les retire de la liste **avant** de filtrer,
     *    car accéder à `bj.joint.bodyA` sur un pointeur mort crasherait.
     *
     * 2. **Destruction explicite des joints vivants** — On identifie tous les
     *    `beamJoints` et `joints` dont `bodyA` ou `bodyB` fait partie des corps
     *    à supprimer, on appelle `destroyJoint()` et on les retire des listes.
     *
     * 3. **Destruction des corps** — Seulement après le nettoyage complet des
     *    joints, on appelle `destroyBody()`. À ce stade, Box2D ne trouvera plus
     *    de joints à détruire implicitement.
     *
     * **Note côté appelant** : le `SimulationScreen` doit aussi invalider toute
     * référence externe (`selectedBeamJoint`, `selectedBodyIndex`) après l'appel,
     * car le HUD accèderait sinon à des objets natifs morts.
     */
    fun deleteArea(p1: Vector2, p2: Vector2) {
        val lowerX = kotlin.math.min(p1.x, p2.x)
        val lowerY = kotlin.math.min(p1.y, p2.y)
        val upperX = kotlin.math.max(p1.x, p2.x)
        val upperY = kotlin.math.max(p1.y, p2.y)

        // 1. Collecter les corps dynamiques dans la zone
        val toDelete = mutableSetOf<Body>()
        world.QueryAABB(
            { fixture ->
                val body = fixture.body
                if (body != groundBody && body.type == BodyDef.BodyType.DynamicBody) {
                    toDelete.add(body)
                }
                true // continuer la recherche
            },
            lowerX, lowerY, upperX, upperY
        )
        if (toDelete.isEmpty()) return

        // 2. Purger d'abord les beamJoints déjà marqués pour destruction
        //    (leur pointeur natif est mort — ne surtout pas y accéder).
        beamJoints.removeAll { it.markedForDestruction }

        // 3. Détruire les beamJoints vivants attachés aux corps supprimés
        val deadBeamJoints = beamJoints.filter { bj ->
            bj.joint.bodyA in toDelete || bj.joint.bodyB in toDelete
        }
        deadBeamJoints.forEach { world.destroyJoint(it.joint) }
        beamJoints.removeAll(deadBeamJoints.toSet())

        // 4. Détruire les joints classiques attachés aux corps supprimés
        val deadJoints = joints.filter { it.bodyA in toDelete || it.bodyB in toDelete }
        deadJoints.forEach { world.destroyJoint(it) }
        joints.removeAll(deadJoints.toSet())

        // 5. Détruire les corps et nettoyer la liste
        toDelete.forEach { world.destroyBody(it) }
        bodies.removeAll(toDelete)
    }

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
