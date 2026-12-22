package com.talia.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.talia.app.data.models.ContactItem

/**
 * Finds the photo of a saved contact by name or phone number, so every avatar in the app
 * (calls, messages, keypad suggestions, call screens, contacts) shows the contact's picture
 * when the contact has one, and the colored initial otherwise.
 */
object ContactPhotoRegistry {
    // Read in composables so avatars refresh once the contacts finish loading
    val version = mutableIntStateOf(0)

    @Volatile
    private var byName: Map<String, String> = emptyMap()

    @Volatile
    private var byNumber: Map<String, String> = emptyMap()

    private fun tail(number: String): String {
        val digits = number.filter { it.isDigit() }
        return if (digits.length > 9) digits.takeLast(9) else digits
    }

    fun update(contacts: List<ContactItem>) {
        val names = HashMap<String, String>()
        val numbers = HashMap<String, String>()
        for (c in contacts) {
            val photo = c.photoUri?.takeIf { it.isNotBlank() } ?: continue
            names[c.displayName.trim().lowercase()] = photo
            val all = if (c.allNumbers.isEmpty()) listOf(c.primaryNumber) else c.allNumbers
            for (n in all) {
                val t = tail(n)
                if (t.length >= 7) numbers[t] = photo
            }
        }
        byName = names
        byNumber = numbers
        version.intValue = version.intValue + 1
    }

    fun lookup(nameOrNumber: String): String? {
        val trimmed = nameOrNumber.trim()
        if (trimmed.isEmpty()) return null
        byName[trimmed.lowercase()]?.let { return it }
        val t = tail(trimmed)
        return if (t.length >= 7) byNumber[t] else null
    }
}

/** Round avatar: contact photo when available, otherwise a colored circle with the initial. */
@Composable
fun PhotoAvatar(
    name: String,
    size: Dp,
    background: Color,
    modifier: Modifier = Modifier,
    letterColor: Color = Color.White,
    fontSize: TextUnit = (size.value * 0.5f).sp,
    letter: String? = null,
    photoUri: String? = null
) {
    val v = ContactPhotoRegistry.version.intValue
    val uri = photoUri ?: remember(name, v) { ContactPhotoRegistry.lookup(name) }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = letter ?: CallUi.avatarInitial(name),
            color = letterColor,
            fontWeight = FontWeight.Normal,
            fontSize = fontSize
        )
        if (uri != null) {
            AsyncImage(
                model = uri,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
