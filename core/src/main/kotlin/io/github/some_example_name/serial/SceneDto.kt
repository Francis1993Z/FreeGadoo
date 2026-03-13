package io.github.some_example_name.serial

/**
 * ## Étape 3 : Stratégie de sérialisation
 *
 * Box2D ne peut pas être sérialisé directement : ses objets ([com.badlogic.gdx.physics.box2d.Body],
 * [com.badlogic.gdx.physics.box2d.Fixture], etc.) sont des wrappers JNI autour de pointeurs C++.
 * Ils ne sont pas des `Serializable` et ne survivent pas à un processus.
 *
 * ### Pattern DTO (Data Transfer Object) + ID stable
 *
 * 1. Chaque [com.badlogic.gdx.physics.box2d.Body] reçoit un **UUID String** stocké dans son
 *    champ `userData` à sa création (voir [sim.BodyFactory]).
 * 2. Lors de la sauvegarde, [SceneSerializer] parcourt les listes de corps et de joints du
 *    [sim.PhysicsWorld] et convertit chacun en un DTO **pur Kotlin** (`data class`).
 * 3. Les joints référencent les corps par leur UUID (`bodyAId`, `bodyBId`) — jamais par pointeur.
 * 4. La liste de DTOs est encapsulée dans [SceneDto] et sérialisée en JSON via `libGDX Json`
 *    (disponible via `ktx-json`).
 * 5. Au chargement, les corps sont recréés depuis leurs DTOs, une `Map<UUID, Body>` est
 *    construite, puis les joints sont recréés en résolvant les références UUID.
 *
 * ### Pourquoi libGDX Json plutôt que kotlinx.serialization ?
 * - Disponible sans dépendance supplémentaire (inclus dans gdx-core).
 * - Gère les `data class` Kotlin via réflexion sans annotation `@Serializable`.
 * - Compatible GWT/Android sans configuration supplémentaire.
 * - `ktx-json` fournit des helpers Kotlin idiomatiques.
 *
 * Pour migrer vers `kotlinx.serialization`, il suffit d'annoter ces data classes avec
 * `@kotlinx.serialization.Serializable` et de remplacer [SceneSerializer] en conséquence.
 */

// ---- Primitives DTO ----

/** Représentation sérialisable d'un [com.badlogic.gdx.math.Vector2]. */
data class Vector2Dto(val x: Float = 0f, val y: Float = 0f)

// ---- Fixture ----

/**
 * Forme géométrique d'un corps + propriétés physiques de la fixture.
 *
 * Le champ [shapeType] détermine quels champs sont pertinents :
 * - `"BOX"`     → [width], [height]
 * - `"CIRCLE"`  → [radius]
 * - `"POLYGON"` → [vertices]
 */
data class FixtureDto(
    val shapeType: String = "BOX",
    val width: Float = 1f,
    val height: Float = 1f,
    val radius: Float = 0.5f,
    val vertices: List<Vector2Dto> = emptyList(),
    val density: Float = 1f,
    val friction: Float = 0.3f,
    val restitution: Float = 0.1f,
    val isSensor: Boolean = false
)

// ---- Corps ----

/**
 * État complet et sérialisable d'un corps Box2D.
 *
 * @param id             UUID stable (= `Body.userData`) pour les références croisées.
 * @param bodyType       `"STATIC"` | `"DYNAMIC"` | `"KINEMATIC"`.
 * @param x, y           Position du centre de masse en mètres.
 * @param angle          Angle de rotation en radians.
 * @param vx, vy         Vitesse linéaire initiale (pour reprendre une simulation en cours).
 * @param angularVelocity Vitesse angulaire initiale (rad/s).
 * @param linearDamping  Amortissement linéaire.
 * @param angularDamping Amortissement angulaire.
 * @param fixture        Forme et propriétés physiques de la fixture principale.
 */
data class BodyDto(
    val id: String = "",
    val bodyType: String = "DYNAMIC",
    val x: Float = 0f,
    val y: Float = 0f,
    val angle: Float = 0f,
    val vx: Float = 0f,
    val vy: Float = 0f,
    val angularVelocity: Float = 0f,
    val linearDamping: Float = 0f,
    val angularDamping: Float = 0f,
    val fixture: FixtureDto = FixtureDto()
)

// ---- Liaisons ----

/**
 * Liaison mécanique entre deux corps.
 *
 * @param id       UUID propre à la liaison (utilisé pour les futures liaisons de liaisons).
 * @param type     `"WELD"` | `"REVOLUTE"` | `"DISTANCE"`.
 * @param bodyAId  UUID du corps A (référence vers [BodyDto.id]).
 * @param bodyBId  UUID du corps B.
 * @param anchorAX, anchorAY  Ancrage sur le corps A en coordonnées **monde** au moment de la capture.
 * @param anchorBX, anchorBY  Ancrage sur le corps B (pertinent pour DISTANCE).
 *
 * Champs spécifiques au type :
 * - REVOLUTE : [enableMotor], [motorSpeed], [maxMotorTorque], [enableLimits], [lowerAngle], [upperAngle]
 * - DISTANCE : [restLength], [frequencyHz], [dampingRatio]
 */
data class JointDto(
    val id: String = "",
    val type: String = "WELD",
    val bodyAId: String = "",
    val bodyBId: String = "",
    val anchorAX: Float = 0f,
    val anchorAY: Float = 0f,
    val anchorBX: Float = 0f,
    val anchorBY: Float = 0f,
    // Revolute
    val enableMotor: Boolean = false,
    val motorSpeed: Float = 0f,
    val maxMotorTorque: Float = 0f,
    val enableLimits: Boolean = false,
    val lowerAngle: Float = 0f,
    val upperAngle: Float = 0f,
    // Distance / Spring
    val restLength: Float = 1f,
    val frequencyHz: Float = 0f,
    val dampingRatio: Float = 0.5f
)

// ---- Scène complète ----

/**
 * Représentation JSON complète d'une scène FreeGadoo.
 *
 * Exemple JSON minimal :
 * ```json
 * {
 *   "version": 1,
 *   "gravityX": 0.0,
 *   "gravityY": -9.81,
 *   "bodies": [
 *     {
 *       "id": "550e8400-e29b-41d4-a716-446655440000",
 *       "bodyType": "STATIC",
 *       "x": 0.0, "y": -5.5,
 *       "fixture": { "shapeType": "BOX", "width": 20.0, "height": 0.5,
 *                    "density": 0.0, "friction": 0.4, "restitution": 0.1 }
 *     },
 *     {
 *       "id": "6ba7b810-9dad-11d1-80b4-00c04fd430c8",
 *       "bodyType": "DYNAMIC",
 *       "x": 0.0, "y": 2.0,
 *       "fixture": { "shapeType": "BOX", "width": 1.0, "height": 1.0,
 *                    "density": 1.0, "friction": 0.3, "restitution": 0.1 }
 *     }
 *   ],
 *   "joints": []
 * }
 * ```
 */
data class SceneDto(
    val version: Int = 1,
    val gravityX: Float = 0f,
    val gravityY: Float = -9.81f,
    val bodies: List<BodyDto> = emptyList(),
    val joints: List<JointDto> = emptyList()
)
