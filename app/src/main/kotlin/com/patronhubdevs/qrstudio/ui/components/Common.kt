package com.patronhubdevs.qrstudio.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.patronhubdevs.qrstudio.domain.payload.PayloadType

fun PayloadType.icon(): ImageVector = when (this) {
    PayloadType.TEXT -> Icons.Rounded.TextFields
    PayloadType.URL -> Icons.Rounded.Link
    PayloadType.WIFI -> Icons.Rounded.Wifi
    PayloadType.CONTACT -> Icons.Rounded.Contacts
    PayloadType.EMAIL -> Icons.Rounded.Email
    PayloadType.SMS -> Icons.Rounded.Sms
    PayloadType.PHONE -> Icons.Rounded.Phone
    PayloadType.CALENDAR -> Icons.Rounded.Event
    PayloadType.GEO -> Icons.Rounded.LocationOn
    PayloadType.PRODUCT -> Icons.Rounded.ShoppingBag
    PayloadType.BUSINESS -> Icons.Rounded.Business
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}
