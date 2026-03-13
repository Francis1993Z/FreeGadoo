package io.github.some_example_name.serial

import com.badlogic.gdx.files.FileHandle
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.physics.box2d.Body
import com.badlogic.gdx.physics.box2d.BodyDef
import com.badlogic.gdx.physics.box2d.CircleShape
import com.badlogic.gdx.physics.box2d.Fixture
import com.badlogic.gdx.physics.box2d.Joint
import com.badlogic.gdx.physics.box2d.PolygonShape
import com.badlogic.gdx.physics.box2d.joints.DistanceJoint
import com.badlogic.gdx.physics.box2d.joints.RevoluteJoint
import com.badlogic.gdx.physics.box2d.joints.WeldJoint
import com.badlogic.gdx.utils.Json
import com.badlogic.gdx.utils.JsonWriter
import io.github.some_example_name.sim.BodyConfig
import io.github.some_example_name.sim.BodyFactory
import io.github.some_example_name.sim.JointFactory
import io.github.some_example_name.sim.PhysicsWorld
import java.util.UUID

/**
 * Sérialise et désérialise une scène FreeGadoo au format JSON via libGDX [Json].
 *
 * ## Stratégie (rappel)
 * Box2D manipule des pointeurs C++ non-sérialisables. Ce serializer opère en deux passes :
 *
 * ### Sauvegarde ([save])
 * 1. Convertit chaque [Body] en [BodyDto] via [Body.toDto] (lecture de position, angle,
 *    vitesse, fixture).
 * 2. Convertit chaque [Joint] en [JointDto] via [Joint.toDto] — les corps sont référencés
 *    par leur UUID (stocké dans `Body.userData`).
 * 3. Encapsule dans [SceneDto] et sérialise en JSON pretty-printed.
 *
 * ### Chargement ([load])
 * 1. Désérialise le JSON en [SceneDto].
 * 2. Recrée les corps dans l'ordre via [BodyFactory], en restaurant position, angle,
 *    vitesse et propriétés de fixture.
 * 3. Construit une `Map<UUID, Body>` pour résoudre les références croisées.
 * 4. Recrée les joints en résolvant `bodyAId`/`bodyBId` via la map.
 */
object SceneSerializer {

    private val json = Json(JsonWriter.OutputType.json).apply {
        setUsePrototypes(false)
        setIgnoreUnknownFields(true)
    }

    // ==================================================================================
    // API publique
    // ==================================================================================

    /**
     * Sauvegarde le [physicsWorld] dans [file] au format JSON.
     *
     * @param file  Peut être un fichier local ([com.badlogic.gdx.Files.FileType.Local])
     *              ou externe. Utilise [com.badlogic.gdx.Gdx.files] pour l'obtenir.
     */
    fun save(physicsWorld: PhysicsWorld, file: FileHandle) {
        val dto = physicsWorld.toDto()
        file.writeString(json.prettyPrint(dto), false, "UTF-8")
    }

    /**
     * Charge une scène depuis [file] dans [physicsWorld].
     *
     * La scène existante est **intégralement détruite** avant le chargement
     * (appel à [PhysicsWorld.clear]).
     */
    fun load(physicsWorld: PhysicsWorld, file: FileHandle) {
        val dto = json.fromJson(SceneDto::class.java, file)
        restoreScene(physicsWorld, dto)
    }

    /**
     * Convertit un [SceneDto] (déjà désérialisé) en objets Box2D vivants.
     * Utile pour les tests unitaires.
     */
    fun restoreScene(physicsWorld: PhysicsWorld, dto: SceneDto) {
        physicsWorld.clear()
        physicsWorld.gravity = Vector2(dto.gravityX, dto.gravityY)

        val bodyMap = mutableMapOf<String, Body>()

        // Passe 1 : corps
        dto.bodies.forEach { bdto ->
            val body = recreateBody(physicsWorld, bdto)
            body.userData = bdto.id
            bodyMap[bdto.id] = body
        }

        // Passe 2 : liaisons (nécessite la map complète)
        dto.joints.forEach { jdto ->
            val bA = bodyMap[jdto.bodyAId] ?: return@forEach
            val bB = bodyMap[jdto.bodyBId] ?: return@forEach
            recreateJoint(physicsWorld, jdto, bA, bB)
        }
    }

    // ==================================================================================
    // Conversion World → DTO
    // ==================================================================================

    private fun PhysicsWorld.toDto() = SceneDto(
        version = 1,
        gravityX = gravity.x,
        gravityY = gravity.y,
        bodies = bodies.mapNotNull { it.toDto() },
        joints = joints.mapNotNull { it.toDto() }
    )

    private fun Body.toDto(): BodyDto? {
        val id = userData as? String ?: return null
        val fixture = fixtureList.firstOrNull() ?: return null
        return BodyDto(
            id = id,
            bodyType = type.toLabel(),
            x = position.x,
            y = position.y,
            angle = angle,
            vx = linearVelocity.x,
            vy = linearVelocity.y,
            angularVelocity = angularVelocity,
            linearDamping = linearDamping,
            angularDamping = angularDamping,
            fixture = fixture.toDto()
        )
    }

    private fun Fixture.toDto(): FixtureDto = when (val s = shape) {
        is PolygonShape -> {
            val verts = (0 until s.vertexCount).map { i ->
                val v = Vector2()
                s.getVertex(i, v)
                Vector2Dto(v.x, v.y)
            }
            // Heuristique : un polygone de 4 sommets rectangulaires est un BOX.
            val isBox = verts.size == 4 &&
                verts.count { it.x > 0 } == 2 && verts.count { it.x < 0 } == 2
            if (isBox) {
                val w = verts.maxOf { it.x } - verts.minOf { it.x }
                val h = verts.maxOf { it.y } - verts.minOf { it.y }
                FixtureDto(
                    shapeType = "BOX", width = w, height = h,
                    density = density, friction = friction, restitution = restitution,
                    isSensor = isSensor
                )
            } else {
                FixtureDto(
                    shapeType = "POLYGON", vertices = verts,
                    density = density, friction = friction, restitution = restitution,
                    isSensor = isSensor
                )
            }
        }
        is CircleShape -> FixtureDto(
            shapeType = "CIRCLE", radius = s.radius,
            density = density, friction = friction, restitution = restitution,
            isSensor = isSensor
        )
        else -> FixtureDto(shapeType = "BOX")
    }

    private fun Joint.toDto(): JointDto? {
        val aId = bodyA.userData as? String ?: return null
        val bId = bodyB.userData as? String ?: return null
        val newId = UUID.randomUUID().toString()
        return when (this) {
            is WeldJoint -> JointDto(
                id = newId, type = "WELD",
                bodyAId = aId, bodyBId = bId,
                anchorAX = getAnchorA().x, anchorAY = getAnchorA().y
            )
            is RevoluteJoint -> JointDto(
                id = newId, type = "REVOLUTE",
                bodyAId = aId, bodyBId = bId,
                anchorAX = getAnchorA().x, anchorAY = getAnchorA().y,
                enableMotor = isMotorEnabled,
                motorSpeed = motorSpeed,
                maxMotorTorque = maxMotorTorque,
                enableLimits = isLimitEnabled,
                lowerAngle = lowerLimit,
                upperAngle = upperLimit
            )
            is DistanceJoint -> JointDto(
                id = newId, type = "DISTANCE",
                bodyAId = aId, bodyBId = bId,
                anchorAX = getAnchorA().x, anchorAY = getAnchorA().y,
                anchorBX = getAnchorB().x, anchorBY = getAnchorB().y,
                restLength = length,
                frequencyHz = frequency,
                dampingRatio = dampingRatio
            )
            else -> null
        }
    }

    private fun BodyDef.BodyType.toLabel() = when (this) {
        BodyDef.BodyType.StaticBody    -> "STATIC"
        BodyDef.BodyType.DynamicBody   -> "DYNAMIC"
        BodyDef.BodyType.KinematicBody -> "KINEMATIC"
    }

    // ==================================================================================
    // Conversion DTO → World
    // ==================================================================================

    private fun recreateBody(physicsWorld: PhysicsWorld, dto: BodyDto): Body {
        val config = BodyConfig(
            position = Vector2(dto.x, dto.y),
            angle = dto.angle,
            density = dto.fixture.density,
            friction = dto.fixture.friction,
            restitution = dto.fixture.restitution,
            isStatic = dto.bodyType == "STATIC",
            linearDamping = dto.linearDamping,
            angularDamping = dto.angularDamping
        )
        val body = when (dto.fixture.shapeType) {
            "BOX"    -> BodyFactory.createBox(physicsWorld, dto.fixture.width, dto.fixture.height, config)
            "CIRCLE" -> BodyFactory.createCircle(physicsWorld, dto.fixture.radius, config)
            "POLYGON" -> {
                val verts = dto.fixture.vertices.map { Vector2(it.x, it.y) }.toTypedArray()
                BodyFactory.createPolygon(physicsWorld, verts, config)
            }
            else -> BodyFactory.createBox(physicsWorld, 1f, 1f, config)
        }
        // Restaure la cinématique (utile pour reprendre une simulation en cours).
        body.setLinearVelocity(dto.vx, dto.vy)
        body.angularVelocity = dto.angularVelocity
        return body
    }

    private fun recreateJoint(
        physicsWorld: PhysicsWorld,
        dto: JointDto,
        bA: Body,
        bB: Body
    ) {
        when (dto.type) {
            "WELD" -> JointFactory.createWeld(
                physicsWorld, bA, bB,
                anchor = Vector2(dto.anchorAX, dto.anchorAY)
            )
            "REVOLUTE" -> JointFactory.createRevolute(
                physicsWorld, bA, bB,
                anchor = Vector2(dto.anchorAX, dto.anchorAY),
                enableMotor = dto.enableMotor,
                motorSpeed = dto.motorSpeed,
                maxTorque = dto.maxMotorTorque,
                enableLimits = dto.enableLimits,
                lowerAngle = dto.lowerAngle,
                upperAngle = dto.upperAngle
            )
            "DISTANCE" -> JointFactory.createSpring(
                physicsWorld, bA, bB,
                anchorA = Vector2(dto.anchorAX, dto.anchorAY),
                anchorB = Vector2(dto.anchorBX, dto.anchorBY),
                frequencyHz = dto.frequencyHz,
                dampingRatio = dto.dampingRatio
            )
        }
    }
}
