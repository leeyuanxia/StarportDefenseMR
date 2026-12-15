package com.starport.defense.mr

import com.pico.spatial.ui.foundation.dsl.DefaultStage
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.starport.defense.mr.content.HomeStage
import com.starport.defense.mr.ui.theme.StarportTheme

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        // The manifest declares one Mixed Stage. Blending the sky must never
        // replace the battle system, its active scene, or the player's table pose.
        DefaultStage {
            StarportTheme {
                HomeStage()
            }
        }
    }
