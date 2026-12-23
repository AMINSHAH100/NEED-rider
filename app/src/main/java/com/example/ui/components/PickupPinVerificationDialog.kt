package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.DeliveryOrder
import com.example.ui.theme.*

@Composable
fun PickupPinVerificationDialog(
    order: DeliveryOrder,
    onConfirmPickupWithPin: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var enteredPin by remember(order.id) { mutableStateOf("") }
    val expectedPin = order.pickupPin.filter { it.isDigit() }.take(4)
    val isFourDigits = enteredPin.length == 4
    val isMismatch = isFourDigits && expectedPin.length == 4 && enteredPin != expectedPin
    val isVerified = isFourDigits && (expectedPin.length != 4 || enteredPin == expectedPin)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 460.dp)
                .testTag("pickup_pin_verification_dialog"),
            shape = RoundedCornerShape(20.dp),
            color = DarkSurface,
            border = BorderStroke(1.dp, OrangePrimary.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(OrangePrimary.copy(alpha = 0.2f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Pin,
                            contentDescription = "পিকআপ পিন যাচাই",
                            tint = OrangePrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "রেস্তোরাঁ পিকআপ পিন যাচাই",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "${order.orderNumber} • ${order.restaurantName}",
                            fontSize = 12.sp,
                            color = OrangeSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_close_pickup_pin_dialog")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "বন্ধ করুন", tint = Color.LightGray)
                    }
                }

                Text(
                    text = "খাবার হ্যান্ডওভার নিশ্চিত করতে রেস্তোরাঁ থেকে পাওয়া ৪-ডিজিটের পিকআপ পিন (Pickup PIN) লিখুন।",
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 17.sp
                )

                OutlinedTextField(
                    value = enteredPin,
                    onValueChange = { raw ->
                        enteredPin = raw.filter { it.isDigit() }.take(4)
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text("৪-ডিজিট পিকআপ পিন", fontSize = 12.sp) },
                    placeholder = { Text("উদাহরণ: 4821", fontSize = 12.sp) },
                    isError = isMismatch,
                    trailingIcon = {
                        if (isVerified) {
                            Icon(Icons.Default.CheckCircle, contentDescription = "সঠিক পিন", tint = SuccessGreen)
                        } else if (isMismatch) {
                            Icon(Icons.Default.Error, contentDescription = "ভুল পিন", tint = ErrorRed)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_pickup_pin")
                )

                if (isMismatch) {
                    Text(
                        text = "ভুল পিন! রেস্তোরাঁ স্টাফের কাছ থেকে সঠিক ৪-ডিজিটের পিন নিন।",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFFF8A80)
                    )
                } else if (isVerified) {
                    Text(
                        text = "✓ পিকআপ পিন যাচাই সম্পন্ন",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = SuccessGreen
                    )
                }

                Button(
                    onClick = { onConfirmPickupWithPin(enteredPin) },
                    enabled = isVerified,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("btn_submit_pickup_pin"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OrangePrimary,
                        disabledContainerColor = Color.DarkGray.copy(alpha = 0.55f)
                    )
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "পিন যাচাই ও পিকআপ সম্পন্ন",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = Color.White
                    )
                }
            }
        }
    }
}
