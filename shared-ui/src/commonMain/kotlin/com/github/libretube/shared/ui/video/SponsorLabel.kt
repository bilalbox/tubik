package com.github.libretube.shared.ui.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.category_exclusive_access
import com.github.libretube.shared.ui.resources.category_selfpromo
import com.github.libretube.shared.ui.resources.category_sponsor
import com.github.libretube.shared.ui.resources.ic_exclusive_content
import com.github.libretube.shared.ui.resources.ic_paid_content
import com.github.libretube.shared.ui.resources.ic_selfpromo_content
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

internal class SponsorLabel(val title: StringResource, val icon: DrawableResource)

/** What SponsorBlock says about a whole video. */
internal fun sponsorLabel(category: String?): SponsorLabel? =
    when (category) {
        "sponsor" -> SponsorLabel(Res.string.category_sponsor, Res.drawable.ic_paid_content)
        "selfpromo" ->
            SponsorLabel(Res.string.category_selfpromo, Res.drawable.ic_selfpromo_content)
        "exclusive_access" ->
            SponsorLabel(Res.string.category_exclusive_access, Res.drawable.ic_exclusive_content)
        else -> null
    }

@Composable
internal fun SponsorChip(sponsor: SponsorLabel, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier,
        RoundedCornerShape(8.dp),
        colors.secondaryContainer,
        colors.onSecondaryContainer,
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            Icon(painterResource(sponsor.icon), null, Modifier.size(18.dp))
            Text(stringResource(sponsor.title), style = MaterialTheme.typography.labelLarge)
        }
    }
}
