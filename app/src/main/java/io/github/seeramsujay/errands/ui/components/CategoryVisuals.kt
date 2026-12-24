package io.github.seeramsujay.errands.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.BakeryDining
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cable
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.LocalPharmacy
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Grass
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.seeramsujay.errands.ui.theme.isDark

data class CategoryLook(val icon: ImageVector, val hue: Float)

fun categoryLook(id: String): CategoryLook = when (id) {
    "frozen" -> CategoryLook(Icons.Rounded.AcUnit, 200f)
    "dairy" -> CategoryLook(Icons.Rounded.LocalDrink, 215f)
    "produce" -> CategoryLook(Icons.Rounded.Grass, 120f)
    "bakery" -> CategoryLook(Icons.Rounded.BakeryDining, 32f)
    "pharmacy" -> CategoryLook(Icons.Rounded.LocalPharmacy, 350f)
    "personal_care" -> CategoryLook(Icons.Rounded.Spa, 300f)
    "hardware" -> CategoryLook(Icons.Rounded.Handyman, 25f)
    "admin_errand" -> CategoryLook(Icons.Rounded.AccountBalance, 260f)
    "snacks" -> CategoryLook(Icons.Rounded.Cookie, 45f)
    "groceries" -> CategoryLook(Icons.Rounded.ShoppingBasket, 90f)
    "organic" -> CategoryLook(Icons.Rounded.Eco, 140f)
    "health" -> CategoryLook(Icons.Rounded.Favorite, 0f)
    "tools" -> CategoryLook(Icons.Rounded.Build, 15f)
    "cables" -> CategoryLook(Icons.Rounded.Cable, 230f)
    "documents" -> CategoryLook(Icons.Rounded.Description, 270f)
    else -> CategoryLook(Icons.Rounded.Inventory2, 250f)
}

/** Soft tonal container + content colour for a category, tuned per theme brightness. */
@Composable
@ReadOnlyComposable
fun categoryColors(id: String): Pair<Color, Color> {
    val hue = categoryLook(id).hue
    return if (MaterialTheme.colorScheme.isDark) {
        Color.hsl(hue, 0.32f, 0.24f) to Color.hsl(hue, 0.75f, 0.82f)
    } else {
        Color.hsl(hue, 0.75f, 0.91f) to Color.hsl(hue, 0.55f, 0.28f)
    }
}
