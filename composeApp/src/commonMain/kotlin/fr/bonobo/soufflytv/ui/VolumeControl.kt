package fr.bonobo.soufflytv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.bonobo.soufflytv.player.PlayerController
import fr.bonobo.soufflytv.ui.theme.Cm
import fr.bonobo.soufflytv.ui.theme.MonoLabel
import kotlinx.coroutines.delay

/*
 * Réglage du son dans le lecteur : un rectangle vertical à droite, « + » en haut, « − » en bas,
 * le niveau entre les deux. Smartphone, tablette et ordinateur (à la télé, la télécommande a ses touches).
 *  - Android : volume média du système (le même que les touches du téléphone).
 *  - PC : volume du lecteur, jusqu'à 200 % pour les chaînes trop faibles ; la molette sur la vidéo marche aussi.
 */

/** Niveau maximum affiché par la jauge (PC : 200 %). */
private const val GAUGE_MAX = 100f

@Composable
internal fun VolumeControl(
    controller: PlayerController,
    modifier: Modifier = Modifier,
    onInteract: () -> Unit = {},
) {
    // Le volume peut changer ailleurs (touches du téléphone, mélangeur du système) : on le relit
    LaunchedEffect(controller) {
        while (true) {
            controller.refreshVolume()
            delay(1_000)
        }
    }
    val percent = controller.volumePercent
    Column(
        modifier
            .width(56.dp)
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(28.dp))
            .border(1.dp, Cm.Outline, RoundedCornerShape(28.dp))
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        VolumeButton("+") {
            controller.volumeUp()
            onInteract()
        }
        // Jauge : remplie en cyan selon le volume (au-delà de 100 %, elle reste pleine et le % le dit)
        Box(
            Modifier
                .width(8.dp)
                .height(110.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Cm.SurfaceHigher),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val fill = if (percent < 0) 0f else (percent / GAUGE_MAX).coerceIn(0f, 1f)
            Box(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(fill)
                    .background(if (percent > 100) Cm.Error else Cm.Cyan),
            )
        }
        Text(
            if (percent < 0) "Son" else "$percent %",
            style = MonoLabel,
            color = if (percent > 100) Cm.Error else Cm.Text,
            fontSize = 11.sp,
            maxLines = 1,
        )
        VolumeButton("−") {
            controller.volumeDown()
            onInteract()
        }
    }
}

@Composable
private fun VolumeButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .background(Cm.SurfaceHigh, CircleShape)
            .tvClickable(shape = CircleShape, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Cm.Cyan, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}
