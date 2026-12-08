package edu.virginia.cs4720.crew.ui.log

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class FoodResult(val name: String, val calories: String, val protein: String, val carbs: String, val fat: String)

private suspend fun findFood(code: String): FoodResult = withContext(Dispatchers.IO) {
    require(code.matches(Regex("[0-9]{8,14}"))) { "Enter an 8–14 digit barcode." }
    val connection = URL("https://world.openfoodfacts.org/api/v2/product/$code?fields=product_name,nutriments").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 10000; connection.readTimeout = 10000
        connection.setRequestProperty("User-Agent", "CrewStudentApp/1.0 (github.com/KelvinBN05/MobileAppDevFinalProject)")
        require(connection.responseCode == 200) { "Food lookup failed. Try again or enter the meal manually." }
        val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        require(json.optInt("status") == 1) { "Product not found. Enter nutrition manually." }
        val product = json.getJSONObject("product")
        val nutrients = product.optJSONObject("nutriments") ?: JSONObject()
        fun nutrient(key: String): String = nutrients.optDouble(key, Double.NaN).takeIf { it.isFinite() && it >= 0 }?.toString().orEmpty()
        FoodResult(product.optString("product_name"), nutrient("energy-kcal_100g"), nutrient("proteins_100g"), nutrient("carbohydrates_100g"), nutrient("fat_100g"))
    } finally { connection.disconnect() }
}

@Composable
fun FoodLookup(onFound: (FoodResult) -> Unit) {
    var barcode by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun lookup(code: String) {
        if (busy) return
        busy = true; message = "Looking up product…"
        scope.launch {
            try { val food = findFood(code); onFound(food); message = "Open Food Facts: values per 100 g/ml. Verify against the package; fill any missing values." }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.message ?: "Lookup failed. You can still enter your meal manually." }
            finally { busy = false }
        }
    }
    OutlinedTextField(barcode, { barcode = it }, label = { Text("Product barcode") }, singleLine = true, enabled = !busy)
    Row {
        OutlinedButton(enabled = !busy, onClick = {
            busy = true
            GmsBarcodeScanning.getClient(context).startScan()
                .addOnSuccessListener { result -> busy = false; barcode = result.rawValue.orEmpty(); lookup(barcode) }
                .addOnCanceledListener { busy = false; message = "Scan cancelled. Manual entry is available." }
                .addOnFailureListener { busy = false; message = "Scanner unavailable. Type the barcode instead." }
        }) { Text("Scan barcode") }
        TextButton(enabled = !busy, onClick = { lookup(barcode) }) { Text("Look up") }
    }
    if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodySmall)
}
