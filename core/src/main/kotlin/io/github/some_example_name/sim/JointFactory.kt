package io.github.some_example_name.sim

import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.physics.box2d.Body
import com.badlogic.gdx.physics.box2d.joints.DistanceJoint
import com.badlogic.gdx.physics.box2d.joints.DistanceJointDef
import com.badlogic.gdx.physics.box2d.joints.RevoluteJoint
import com.badlogic.gdx.physics.box2d.joints.RevoluteJointDef
import com.badlogic.gdx.physics.box2d.joints.WeldJoint
import com.badlogic.gdx.physics.box2d.joints.WeldJointDef

/**
 * Fabrique de liaisons mécaniques Box2D.
 *
 * Toutes les méthodes enregistrent la liaison créée dans [PhysicsWorld.joints]
 * pour permettre la sérialisation et le nettoyage centralisé.
 *
 * Stratégie de définition : on instancie explicitement les [*JointDef] libGDX
 * puis on appelle [com.badlogic.gdx.physics.box2d.World.createJoint]. Cela reste
 * compatible avec n'importe quelle version de gdx-box2d sans dépendre du DSL
 * ktx-box2d pour les joints (dont l'API peut varier selon la version).
 */
object JointFactory {

    /**
     * **Ancrage rigide** : soude [bodyA] et [bodyB] ensemble sans degrés de liberté.
     *
     * Usage typique : fixer un objet au décor (en passant un corps statique comme [bodyA]).
     *
     * @param anchor Point d'ancrage dans le repère monde.
     */
    fun createWeld(
        physicsWorld: PhysicsWorld,
        bodyA: Body,
        bodyB: Body,
        anchor: Vector2
    ): WeldJoint {
        val def = WeldJointDef().apply {
            initialize(bodyA, bodyB, anchor)
            referenceAngle = bodyB.angle - bodyA.angle
        }
        return (physicsWorld.world.createJoint(def) as WeldJoint)
            .also { physicsWorld.joints.add(it) }
    }

    /**
     * **Rotule / pivot** : laisse [bodyB] pivoter librement autour d'[anchor]
     * par rapport à [bodyA].
     *
     * @param anchor       Point de pivot dans le repère monde.
     * @param enableMotor  Active le moteur de rotation.
     * @param motorSpeed   Vitesse angulaire cible du moteur (rad/s).
     * @param maxTorque    Couple maximal que le moteur peut exercer (N·m).
     * @param enableLimits Active les butées angulaires.
     * @param lowerAngle   Angle minimal autorisé (rad).
     * @param upperAngle   Angle maximal autorisé (rad).
     */
    fun createRevolute(
        physicsWorld: PhysicsWorld,
        bodyA: Body,
        bodyB: Body,
        anchor: Vector2,
        enableMotor: Boolean = false,
        motorSpeed: Float = 0f,
        maxTorque: Float = 0f,
        enableLimits: Boolean = false,
        lowerAngle: Float = 0f,
        upperAngle: Float = 0f
    ): RevoluteJoint {
        val def = RevoluteJointDef().apply {
            initialize(bodyA, bodyB, anchor)
            this.enableMotor = enableMotor
            this.motorSpeed = motorSpeed
            this.maxMotorTorque = maxTorque
            this.enableLimit = enableLimits
            this.lowerAngle = lowerAngle
            this.upperAngle = upperAngle
        }
        return (physicsWorld.world.createJoint(def) as RevoluteJoint)
            .also { physicsWorld.joints.add(it) }
    }

    /**
     * **Ressort / distance** : maintient une distance de référence entre
     * deux points d'ancrage, avec amortissement optionnel (DistanceJoint).
     *
     * @param anchorA      Point d'attache sur [bodyA] (repère monde).
     * @param anchorB      Point d'attache sur [bodyB] (repère monde).
     * @param frequencyHz  Fréquence de résonance du ressort (Hz). 0 → liaison rigide.
     * @param dampingRatio Ratio d'amortissement [0 = élastique, 1 = critique].
     */
    fun createSpring(
        physicsWorld: PhysicsWorld,
        bodyA: Body,
        bodyB: Body,
        anchorA: Vector2,
        anchorB: Vector2,
        frequencyHz: Float = 4f,
        dampingRatio: Float = 0.5f
    ): DistanceJoint {
        val def = DistanceJointDef().apply {
            initialize(bodyA, bodyB, anchorA, anchorB)
            this.frequencyHz = frequencyHz
            this.dampingRatio = dampingRatio
        }
        return (physicsWorld.world.createJoint(def) as DistanceJoint)
            .also { physicsWorld.joints.add(it) }
    }

    /**
     * Soude les segments d'une grille 2D (réseau cristallin) avec des [WeldJoint] élastiques.
     *
     * - **Soudures horizontales** (col ↔ col+1 sur chaque ligne) :
     *   l'épaisseur de flexion est [segHeight] (la hauteur du segment).
     * - **Soudures verticales** (row ↔ row+1 sur chaque colonne) :
     *   l'épaisseur de flexion est [segWidth] (la largeur du segment).
     *
     * Les torques limites sont calculés selon la formule d'Euler-Bernoulli,
     * identiquement à [weldBeamSegments].
     *
     * @param grid      Grille indexée [row][col] créée par [BodyFactory.createSegmentedGrid].
     * @param material  Propriétés du matériau (seuils, fréquence, etc.).
     * @param segWidth  Largeur d'un segment (mètres).
     * @param segHeight Hauteur d'un segment (mètres).
     * @return Liste de tous les [BeamJoint] créés (horizontaux puis verticaux).
     */
    fun weldGrid(
        physicsWorld: PhysicsWorld,
        grid: List<List<Body>>,
        material: MaterialProperties,
        segWidth: Float,
        segHeight: Float
    ): List<BeamJoint> {
        val rows = grid.size
        val cols = grid[0].size
        val result = mutableListOf<BeamJoint>()

        // --- Pré-calcul des torques pour les soudures HORIZONTALES (h = segHeight) ---
        val bH = 1.0f
        val hH = segHeight
        val iH = (bH * Math.pow(hH.toDouble(), 3.0)).toFloat() / 12f
        val yH = hH / 2f
        val yieldTorqueH    = ((material.yieldStressMPa * 1_000_000f) * iH) / yH
        val ultimateTorqueH = ((material.ultimateStressMPa * 1_000_000f) * iH) / yH

        // --- Pré-calcul des torques pour les soudures VERTICALES (h = segWidth) ---
        val bV = 1.0f
        val hV = segWidth
        val iV = (bV * Math.pow(hV.toDouble(), 3.0)).toFloat() / 12f
        val yV = hV / 2f
        val yieldTorqueV    = ((material.yieldStressMPa * 1_000_000f) * iV) / yV
        val ultimateTorqueV = ((material.ultimateStressMPa * 1_000_000f) * iV) / yV

        // --- Soudures HORIZONTALES (voisins gauche-droite) ---
        for (row in 0 until rows) {
            for (col in 0 until cols - 1) {
                val bodyA = grid[row][col]
                val bodyB = grid[row][col + 1]
                val anchor = Vector2(bodyA.position).add(bodyB.position).scl(0.5f)

                val def = WeldJointDef().apply {
                    initialize(bodyA, bodyB, anchor)
                    frequencyHz  = material.frequencyHz
                    dampingRatio = material.dampingRatio
                    collideConnected = false
                }
                val weldJoint = physicsWorld.world.createJoint(def) as WeldJoint
                result.add(
                    BeamJoint(
                        joint = weldJoint,
                        material = material,
                        yieldTorque = yieldTorqueH,
                        ultimateTorque = ultimateTorqueH
                    ).also { physicsWorld.beamJoints.add(it) }
                )
            }
        }

        // --- Soudures VERTICALES (voisins bas-haut) ---
        for (row in 0 until rows - 1) {
            for (col in 0 until cols) {
                val bodyA = grid[row][col]
                val bodyB = grid[row + 1][col]
                val anchor = Vector2(bodyA.position).add(bodyB.position).scl(0.5f)

                val def = WeldJointDef().apply {
                    initialize(bodyA, bodyB, anchor)
                    frequencyHz  = material.frequencyHz
                    dampingRatio = material.dampingRatio
                    collideConnected = false
                }
                val weldJoint = physicsWorld.world.createJoint(def) as WeldJoint
                result.add(
                    BeamJoint(
                        joint = weldJoint,
                        material = material,
                        yieldTorque = yieldTorqueV,
                        ultimateTorque = ultimateTorqueV
                    ).also { physicsWorld.beamJoints.add(it) }
                )
            }
        }

        return result
    }

    /**
     * Soude les segments d'une poutre les uns aux autres avec des [WeldJoint] élastiques.
     *
     * Pour chaque paire (i, i+1) de [segments] :
     * - L'ancre est le point milieu entre les deux centres.
     * - Les paramètres élastiques viennent du [material].
     * - `collideConnected = false` empêche les collisions internes entre segments adjacents.
     *
     * Les [BeamJoint] créés sont ajoutés dans [PhysicsWorld.beamJoints] et **non** dans
     * [PhysicsWorld.joints] (cycle de vie distinct — recréation à chaque déformation plastique).
     *
     * **Calcul des torques selon Euler-Bernoulli :**
     * Le couple limite est calculé à partir de la contrainte du matériau et de la géométrie :
     * - I = (b × h³) / 12  (moment quadratique)
     * - y = h / 2          (distance à la fibre neutre)
     * - T = (σ × 10⁶ × I) / y
     *
     * @param thickness Épaisseur de la poutre en mètres (hauteur h de la section).
     * @return Liste ordonnée des [BeamJoint] créés (N-1 joints pour N segments).
     */
    fun weldBeamSegments(
        physicsWorld: PhysicsWorld,
        segments: List<Body>,
        material: MaterialProperties,
        thickness: Float
    ): List<BeamJoint> {
        require(segments.size >= 2) { "Il faut au moins 2 segments pour créer des joints." }

        // CALCUL PHYSIQUE (Formule de flexion d'Euler-Bernoulli)
        // Profondeur effective : aligne l'échelle 3D (MPa) avec l'échelle 2D (Box2D).
        // density (kg/m²) = realDensityKgM3 (kg/m³) × depth (m)  →  depth = density / realDensityKgM3
       // val b = material.density / material.realDensityKgM3
        val b = 1.0f
        val h = thickness
        val I = (b * Math.pow(h.toDouble(), 3.0)).toFloat() / 12f
        val y = h / 2f

        // Conversion MPa -> Pa (* 1_000_000)
        val yieldTorque = ((material.yieldStressMPa * 1_000_000f) * I) / y
        val ultimateTorque = ((material.ultimateStressMPa * 1_000_000f) * I) / y

        return (0 until segments.size - 1).map { i ->
            val bodyA = segments[i]
            val bodyB = segments[i + 1]

            // Ancre = milieu entre les deux centres des segments
            val anchor = Vector2(bodyA.position).add(bodyB.position).scl(0.5f)

            val def = WeldJointDef().apply {
                // Ne PAS utiliser initialize() — il recalculerait referenceAngle
                // en fonction des positions courantes, ce qui est souhaité ici
                // uniquement à la création initiale. On l'utilise une seule fois.
                initialize(bodyA, bodyB, anchor)
                frequencyHz  = material.frequencyHz
                dampingRatio = material.dampingRatio
                collideConnected = false
            }

            val weldJoint = physicsWorld.world.createJoint(def) as WeldJoint
            BeamJoint(
                joint = weldJoint,
                material = material,
                yieldTorque = yieldTorque,
                ultimateTorque = ultimateTorque
            ).also { physicsWorld.beamJoints.add(it) }
        }
    }
}
