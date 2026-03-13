package io.github.some_example_name.render

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.physics.box2d.Box2DDebugRenderer
import com.badlogic.gdx.physics.box2d.World
import com.badlogic.gdx.utils.Disposable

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

    private val debugRenderer = Box2DDebugRenderer(
        /* drawBodies      */ true,
        /* drawJoints      */ true,
        /* drawAABBs       */ false,
        /* drawInactiveBodies */ true,
        /* drawVelocities  */ true,
        /* drawContacts    */ true
    )

    /** Appelé à chaque frame, après [OrthographicCamera.update]. */
    fun render() {
        Gdx.gl.glClearColor(0.15f, 0.15f, 0.2f, 1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        debugRenderer.render(world, camera.combined)
    }

    override fun dispose() = debugRenderer.dispose()
}
