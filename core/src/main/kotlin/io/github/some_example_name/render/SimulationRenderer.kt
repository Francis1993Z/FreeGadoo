package io.github.some_example_name.render

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.math.Vector3
import com.badlogic.gdx.physics.box2d.Box2DDebugRenderer
import com.badlogic.gdx.physics.box2d.World
import com.badlogic.gdx.utils.Disposable
import ktx.graphics.use

/**
 * Responsable du rendu visuel de la scène physique.
 *
 * Utilise [Box2DDebugRenderer] pour afficher automatiquement les fixtures,
 * les AABB, les joints et les vecteurs de contact — idéal pour la phase de
 * développement et pour un outil de type "bac à sable".
 *
 * Pour une production graphique soignée, remplacer/compléter par un
 * [com.badlogic.gdx.graphics.glutils.ShapeRenderer] ou un système de sprites.
 */
class SimulationRenderer(
    private val world: World,
    private val camera: OrthographicCamera
) : Disposable {

    private val debugRenderer = Box2DDebugRenderer()

    private val shapeRenderer = ShapeRenderer()
    private val batch = SpriteBatch()
    private val previewFont: BitmapFont = run {
        val generator = FreeTypeFontGenerator(Gdx.files.internal("Noto_Sans/static/NotoSans-Regular.ttf"))
        val param = FreeTypeFontGenerator.FreeTypeFontParameter().apply {
            size = 14
            color = Color(1f, 0.8f, 0f, 1f)
        }
        val f = generator.generateFont(param)
        generator.dispose()
        f
    }

    private val previewColor = Color(1f, 0.8f, 0f, 0.7f)

    /** Appelé à chaque frame, après [OrthographicCamera.update]. */
    fun render(flags: DebugDrawFlags = DebugDrawFlags()) {
        Gdx.gl.glClearColor(0.15f, 0.15f, 0.2f, 1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)

        debugRenderer.isDrawBodies = flags.drawBodies
        debugRenderer.isDrawJoints = flags.drawJoints
        debugRenderer.isDrawAABBs = flags.drawAABBs
        debugRenderer.isDrawInactiveBodies = flags.drawInactiveBodies
        debugRenderer.isDrawVelocities = flags.drawVelocities
        debugRenderer.isDrawContacts = flags.drawContacts

        debugRenderer.render(world, camera.combined)
    }

    /**
     * Dessine une ligne de prévisualisation entre [start] et [end] dans l'espace monde,
     * avec un label flottant indiquant la longueur et l'angle.
     */
    fun renderBeamPreview(start: Vector2, end: Vector2) {
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)

        shapeRenderer.projectionMatrix = camera.combined
        shapeRenderer.use(ShapeRenderer.ShapeType.Line) {
            shapeRenderer.color = previewColor
            // Ligne principale
            shapeRenderer.line(start, end)

            // Petits cercles aux extrémités
            shapeRenderer.circle(start.x, start.y, 0.08f, 16)
            shapeRenderer.circle(end.x, end.y, 0.08f, 16)
        }

        // Label flottant au milieu de la ligne (coordonnées écran)
        val midWorld = Vector2(start).add(end).scl(0.5f)
        val screenPos = camera.project(Vector3(midWorld.x, midWorld.y, 0f))
        val length = start.dst(end)
        val angleDeg = Vector2(end).sub(start).angleDeg()

        batch.use {
            previewFont.draw(it, "${"%.2f".format(length)} m  ${"%.1f".format(angleDeg)}°",
                screenPos.x + 8f, screenPos.y + 20f)
        }

        Gdx.gl.glDisable(GL20.GL_BLEND)
    }

    /**
     * Dessine un rectangle de sélection rouge semi-transparent entre [start] et [end],
     * utilisé pour la prévisualisation de l'outil de suppression par zone.
     */
    fun renderDeleteAreaPreview(start: Vector2, end: Vector2) {
        val minX = kotlin.math.min(start.x, end.x)
        val minY = kotlin.math.min(start.y, end.y)
        val maxX = kotlin.math.max(start.x, end.x)
        val maxY = kotlin.math.max(start.y, end.y)
        val w = maxX - minX
        val h = maxY - minY

        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)

        shapeRenderer.projectionMatrix = camera.combined

        // Fond rouge semi-transparent
        shapeRenderer.use(ShapeRenderer.ShapeType.Filled) {
            shapeRenderer.color = Color(1f, 0f, 0f, 0.15f)
            shapeRenderer.rect(minX, minY, w, h)
        }

        // Bordure rouge vive
        shapeRenderer.use(ShapeRenderer.ShapeType.Line) {
            shapeRenderer.color = Color(1f, 0.2f, 0.2f, 0.85f)
            shapeRenderer.rect(minX, minY, w, h)
        }

        Gdx.gl.glDisable(GL20.GL_BLEND)
    }

    override fun dispose() {
        debugRenderer.dispose()
        shapeRenderer.dispose()
        batch.dispose()
        previewFont.dispose()
    }
}
