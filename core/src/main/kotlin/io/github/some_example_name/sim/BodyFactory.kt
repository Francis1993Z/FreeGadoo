package io.github.some_example_name.sim

import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.physics.box2d.Body
import com.badlogic.gdx.physics.box2d.BodyDef
import ktx.box2d.body
import ktx.box2d.box
import ktx.box2d.circle
import ktx.box2d.polygon
import java.util.UUID

/**
 * Paramètres communs à tous les corps physiques.
 *
 * @param position    Position initiale en mètres (repère monde Box2D).
 * @param angle       Angle initial en radians.
 * @param density     Densité de la fixture (kg/m²).
 * @param friction    Coefficient de friction [0, 1].
 * @param restitution Coefficient de restitution/rebond [0, 1].
 * @param isStatic    Si `true` → [BodyDef.BodyType.StaticBody], sinon [BodyDef.BodyType.DynamicBody].
 * @param linearDamping  Amortissement linéaire (résistance à la translation).
 * @param angularDamping Amortissement angulaire (résistance à la rotation).
 */
data class BodyConfig(
    val position: Vector2 = Vector2.Zero.cpy(),
    val angle: Float = 0f,
    val density: Float = 1f,
    val friction: Float = 0.3f,
    val restitution: Float = 0.1f,
    val isStatic: Boolean = false,
    val linearDamping: Float = 0f,
    val angularDamping: Float = 0f,
    val groupIndex: Short = 0
)

/**
 * Fabrique de corps Box2D utilisant le DSL ktx-box2d.
 *
 * Chaque corps créé reçoit un UUID en [Body.userData] qui sert de clé stable
 * pour la sérialisation et le système de liaisons.
 */
object BodyFactory {

    /**
     * Compteur de groupIndex négatifs pour le filtrage par entité.
     * Chaque grille créée reçoit un groupIndex unique ; les fixtures
     * partageant un même groupIndex négatif ne se percutent jamais entre elles.
     */
    private var nextEntityGroupIndex: Short = -1

    /** Génère le prochain groupIndex négatif unique. */
    private fun allocateGroupIndex(): Short {
        val id = nextEntityGroupIndex
        nextEntityGroupIndex--
        return id
    }

    /** Rectangle (ou carré si width == height). */
    fun createBox(
        physicsWorld: PhysicsWorld,
        width: Float,
        height: Float,
        config: BodyConfig = BodyConfig()
    ): Body = physicsWorld.world.body {
        type = if (config.isStatic) BodyDef.BodyType.StaticBody else BodyDef.BodyType.DynamicBody
        position.set(config.position)
        angle = config.angle
        linearDamping = config.linearDamping
        angularDamping = config.angularDamping
        box(width, height) {
            density = config.density
            friction = config.friction
            restitution = config.restitution
            filter.groupIndex = config.groupIndex
        }
        userData = UUID.randomUUID().toString()
    }.also { physicsWorld.bodies.add(it) }

    /** Disque (cercle). */
    fun createCircle(
        physicsWorld: PhysicsWorld,
        radius: Float,
        config: BodyConfig = BodyConfig()
    ): Body = physicsWorld.world.body {
        type = if (config.isStatic) BodyDef.BodyType.StaticBody else BodyDef.BodyType.DynamicBody
        position.set(config.position)
        angle = config.angle
        linearDamping = config.linearDamping
        angularDamping = config.angularDamping
        circle(radius) {
            density = config.density
            friction = config.friction
            restitution = config.restitution
            filter.groupIndex = config.groupIndex
        }
        userData = UUID.randomUUID().toString()
    }.also { physicsWorld.bodies.add(it) }

    /**
     * Polygone convexe arbitraire.
     *
     * @param vertices Sommets exprimés en coordonnées LOCALES au corps, sens anti-horaire.
     *                 Box2D limite à 8 sommets maximum.
     */
    fun createPolygon(
        physicsWorld: PhysicsWorld,
        vertices: Array<Vector2>,
        config: BodyConfig = BodyConfig()
    ): Body = physicsWorld.world.body {
        type = if (config.isStatic) BodyDef.BodyType.StaticBody else BodyDef.BodyType.DynamicBody
        position.set(config.position)
        angle = config.angle
        linearDamping = config.linearDamping
        angularDamping = config.angularDamping
        polygon(*vertices) {
            density = config.density
            friction = config.friction
            restitution = config.restitution
            filter.groupIndex = config.groupIndex
        }
        userData = UUID.randomUUID().toString()
    }.also { physicsWorld.bodies.add(it) }

    /**
     * Poutre segmentée : crée N corps rectangulaires alignés entre [start] et [end].
     *
     * Chaque segment est un `DynamicBody` de dimensions `(segLen × thickness)`, orienté
     * selon l'angle de la droite [start]→[end]. Les segments sont ensuite reliés par
     * [JointFactory.weldBeamSegments] avec les propriétés du [material].
     *
     * @param start     Point de départ de la poutre (repère monde, en mètres).
     * @param end       Point d'arrivée de la poutre (repère monde, en mètres).
     * @param segments  Nombre de segments (≥ 2).
     * @param thickness Hauteur de la section transversale de la poutre (mètres).
     * @param material  Matériau déterminant la densité des segments.
     * @return Liste ordonnée des corps créés, de [start] vers [end].
     */
    fun createSegmentedBeam(
        physicsWorld: PhysicsWorld,
        start: Vector2,
        end: Vector2,
        segments: Int,
        thickness: Float = 0.15f,
        material: MaterialProperties = MaterialProperties.Steel
    ): List<Body> {
        require(segments >= 2) { "Une poutre doit avoir au moins 2 segments." }

        val dir = Vector2(end).sub(start)
        val totalLength = dir.len()
        val segLen = totalLength / segments
        val angle = dir.angleRad()
        val step = Vector2(dir).nor().scl(segLen)

        return (0 until segments).map { i ->
            // Centre du segment i
            val cx = start.x + step.x * (i + 0.5f)
            val cy = start.y + step.y * (i + 0.5f)
            createBox(
                physicsWorld,
                segLen, thickness,
                BodyConfig(
                    position = Vector2(cx, cy),
                    angle = angle,
                    density = material.density,
                    friction = 0.4f,
                    restitution = 0.0f
                )
            )
        }
    }

    /**
     * Réseau cristallin 2D (Soft Body destructible) : crée une grille [cols]×[rows]
     * de petits rectangles dynamiques entre les coins [start] (bas-gauche) et [end] (haut-droite).
     *
     * Tous les segments de la grille partagent un **groupIndex négatif** unique,
     * empêchant toute collision interne (y compris diagonale) entre les blocs de
     * cette même entité. Les collisions avec les autres corps du monde restent actives.
     *
     * Les segments sont ensuite soudés par [JointFactory.weldGrid].
     *
     * @param start    Coin bas-gauche du rectangle (repère monde, en mètres).
     * @param end      Coin haut-droite du rectangle (repère monde, en mètres).
     * @param cols     Nombre de colonnes de la grille (≥ 2).
     * @param rows     Nombre de lignes de la grille (≥ 2).
     * @param material Matériau déterminant la densité des segments.
     * @return Grille indexée [row][col], de bas en haut et de gauche à droite.
     */
    fun createSegmentedGrid(
        physicsWorld: PhysicsWorld,
        start: Vector2,
        end: Vector2,
        cols: Int = 5,
        rows: Int = 5,
        material: MaterialProperties = MaterialProperties.Steel
    ): List<List<Body>> {
        require(cols >= 2 && rows >= 2) { "La grille doit avoir au moins 2×2 segments." }

        val groupIndex = allocateGroupIndex()

        val totalWidth  = kotlin.math.abs(end.x - start.x)
        val totalHeight = kotlin.math.abs(end.y - start.y)
        val segWidth  = totalWidth  / cols
        val segHeight = totalHeight / rows

        // Coin bas-gauche réel (en cas d'inversion start/end)
        val originX = kotlin.math.min(start.x, end.x)
        val originY = kotlin.math.min(start.y, end.y)

        return (0 until rows).map { row ->
            (0 until cols).map { col ->
                val cx = originX + segWidth  * (col + 0.5f)
                val cy = originY + segHeight * (row + 0.5f)
                createBox(
                    physicsWorld,
                    segWidth, segHeight,
                    BodyConfig(
                        position = Vector2(cx, cy),
                        density = material.density,
                        friction = 0.4f,
                        restitution = 0.0f,
                        groupIndex = groupIndex
                    )
                )
            }
        }
    }

    /**
     * Triangle isocèle centré sur l'origine locale.
     *
     * @param size Longueur approximative d'un côté en mètres.
     */
    fun createTriangle(
        physicsWorld: PhysicsWorld,
        size: Float,
        config: BodyConfig = BodyConfig()
    ): Body {
        val h = size / 2f
        return createPolygon(
            physicsWorld,
            arrayOf(Vector2(0f, h), Vector2(-h, -h), Vector2(h, -h)),
            config
        )
    }
}
