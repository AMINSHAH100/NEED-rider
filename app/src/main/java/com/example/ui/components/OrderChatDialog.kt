package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.DeliveryOrder
import com.example.data.OrderChatMessage
import com.example.data.OrderChatRole
import com.example.ui.theme.BlueAccent
import com.example.ui.theme.DarkBackground
import com.example.ui.theme.DarkCard
import com.example.ui.theme.DarkSurface
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OrangePrimary
import com.example.ui.theme.OrangeSecondary
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun OrderChatDialog(
    order: DeliveryOrder,
    messages: List<OrderChatMessage>,
    selectedRecipient: OrderChatRole,
    unreadByRecipient: Map<OrderChatRole, Int>,
    isSending: Boolean,
    allowCustomerChat: Boolean = true,
    allowRestaurantChat: Boolean = true,
    onSelectRecipient: (OrderChatRole) -> Unit,
    onSendMessage: (OrderChatRole, String) -> Unit,
    onDismiss: () -> Unit
) {
    LaunchedEffect(allowCustomerChat, allowRestaurantChat) {
        if (!allowCustomerChat && !allowRestaurantChat) {
            onDismiss()
        }
    }

    val activeRecipient = when {
        selectedRecipient == OrderChatRole.RESTAURANT && allowRestaurantChat -> OrderChatRole.RESTAURANT
        selectedRecipient == OrderChatRole.CUSTOMER && allowCustomerChat -> OrderChatRole.CUSTOMER
        allowCustomerChat -> OrderChatRole.CUSTOMER
        else -> OrderChatRole.RESTAURANT
    }

    // Strict defense-in-depth UI filter: render ONLY 1-to-1 private messages between Rider & activeRecipient
    val pairMessages = remember(messages, activeRecipient) {
        messages.filter { msg ->
            msg.isVisibleTo(OrderChatRole.RIDER) &&
                msg.isInPairThread(OrderChatRole.RIDER, activeRecipient)
        }
    }

    var draftText by remember(order.id) { mutableStateOf("") }
    val listState = rememberLazyListState()

    val quickReplyPresets = remember(activeRecipient) {
        if (activeRecipient == OrderChatRole.CUSTOMER) {
            listOf(
                "Sto arrivando",
                "Citofono?",
                "Sono arrivato!",
                "Grazie"
            )
        } else {
            listOf(
                "Ordine quasi pronto?",
                "Sono arrivato al ristorante",
                "Grazie"
            )
        }
    }

    LaunchedEffect(pairMessages.size, activeRecipient) {
        if (pairMessages.isNotEmpty()) {
            listState.animateScrollToItem(pairMessages.lastIndex)
        }
    }

    fun submitDraft() {
        val clean = draftText.trim()
        if (clean.isNotEmpty() && !isSending) {
            draftText = ""
            onSendMessage(activeRecipient, clean)
        }
    }

    val recipientAccent = if (activeRecipient == OrderChatRole.CUSTOMER) BlueAccent else OrangeSecondary
    val recipientDisplayName = if (activeRecipient == OrderChatRole.CUSTOMER) {
        order.customerName.ifBlank { "Customer" }
    } else {
        order.restaurantName.ifBlank { "Restaurant" }
    }
    val recipientRoleLabel = if (activeRecipient == OrderChatRole.CUSTOMER) "Customer" else "Restaurant"

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.86f)
                .imePadding()
                .testTag("order_chat_dialog"),
            shape = RoundedCornerShape(20.dp),
            color = DarkBackground,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Surface(
                    color = DarkSurface,
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .background(recipientAccent.copy(alpha = 0.2f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Chat,
                                        contentDescription = "Order Chat",
                                        tint = recipientAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Order Chat • ${order.orderNumber.ifBlank { "#${order.id.take(6).uppercase()}" }}",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$recipientRoleLabel: $recipientDisplayName",
                                        fontSize = 11.sp,
                                        color = recipientAccent,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("order_chat_close_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "চ্যাট বন্ধ করুন",
                                    tint = TextSecondary
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Strict 1-to-1 Private Recipient Selector (dynamically filtered by Admin chat toggles)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (allowCustomerChat) {
                                RecipientTabButton(
                                    label = "Customer",
                                    icon = Icons.Default.Person,
                                    selected = activeRecipient == OrderChatRole.CUSTOMER,
                                    unreadCount = unreadByRecipient[OrderChatRole.CUSTOMER] ?: 0,
                                    accentColor = BlueAccent,
                                    onClick = { onSelectRecipient(OrderChatRole.CUSTOMER) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("order_chat_recipient_customer")
                                )
                            }
                            if (allowRestaurantChat) {
                                RecipientTabButton(
                                    label = "Restaurant",
                                    icon = Icons.Default.Storefront,
                                    selected = activeRecipient == OrderChatRole.RESTAURANT,
                                    unreadCount = unreadByRecipient[OrderChatRole.RESTAURANT] ?: 0,
                                    accentColor = OrangeSecondary,
                                    onClick = { onSelectRecipient(OrderChatRole.RESTAURANT) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("order_chat_recipient_restaurant")
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = SuccessGreen,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = if (activeRecipient == OrderChatRole.CUSTOMER) {
                                    "প্রাইভেট ১-টু-১ চ্যাট (শুধু Rider ও Customer দেখবেন)"
                                } else {
                                    "প্রাইভেট ১-টু-১ চ্যাট (শুধু Rider ও Restaurant দেখবেন)"
                                },
                                fontSize = 10.sp,
                                color = TextSecondary
                            )
                        }
                    }
                }

                HorizontalDivider(color = DarkCard)

                // Pair Messages List
                if (pairMessages.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = if (activeRecipient == OrderChatRole.CUSTOMER) {
                                    Icons.Default.Person
                                } else {
                                    Icons.Default.Storefront
                                },
                                contentDescription = null,
                                tint = recipientAccent.copy(alpha = 0.55f),
                                modifier = Modifier.size(42.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "$recipientRoleLabel-এর সাথে প্রাইভেট চ্যাট",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (activeRecipient == OrderChatRole.CUSTOMER) {
                                    "এখানে পাঠানো মেসেজ শুধু Customer দেখবেন, Restaurant নয়।"
                                } else {
                                    "এখানে পাঠানো মেসেজ শুধু Restaurant দেখবে, Customer নয়।"
                                },
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("order_chat_messages_list"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            items = pairMessages,
                            key = { it.id }
                        ) { msg ->
                            OrderChatMessageBubble(message = msg)
                        }
                    }
                }

                HorizontalDivider(color = DarkCard)

                // Quick-reply preset chips + Composer bar
                Surface(
                    color = DarkSurface,
                    shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            items(quickReplyPresets) { preset ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = DarkCard,
                                    border = BorderStroke(1.dp, OrangePrimary.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable(enabled = !isSending) {
                                            onSendMessage(activeRecipient, preset)
                                        }
                                        .testTag("order_chat_quick_reply_${preset.lowercase().replace(" ", "_")}")
                                ) {
                                    Text(
                                        text = preset,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = OrangeSecondary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = draftText,
                                onValueChange = { draftText = it },
                                placeholder = {
                                    Text(
                                        text = "$recipientRoleLabel-কে মেসেজ লিখুন...",
                                        fontSize = 13.sp,
                                        color = TextSecondary
                                    )
                                },
                                maxLines = 3,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { submitDraft() }),
                                shape = RoundedCornerShape(22.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary,
                                    focusedContainerColor = DarkCard,
                                    unfocusedContainerColor = DarkCard,
                                    focusedBorderColor = recipientAccent,
                                    unfocusedBorderColor = Color.DarkGray
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("order_chat_input_field")
                            )

                            val canSend = draftText.trim().isNotEmpty() && !isSending
                            Surface(
                                shape = CircleShape,
                                color = if (canSend) SuccessGreen else DarkCard,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = canSend) { submitDraft() }
                                    .testTag("order_chat_send_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (isSending) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                            color = TextPrimary
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Send,
                                            contentDescription = "মেসেজ পাঠান",
                                            tint = if (canSend) Color.White else TextSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecipientTabButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    unreadCount: Int,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accentColor.copy(alpha = 0.22f) else DarkCard,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accentColor else Color.DarkGray.copy(alpha = 0.7f)
        ),
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) accentColor else TextSecondary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = if (selected) Color.White else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (unreadCount > 0) {
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    shape = CircleShape,
                    color = ErrorRed
                ) {
                    Text(
                        text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OrderChatMessageBubble(
    message: OrderChatMessage
) {
    val isMine = message.senderRole == OrderChatRole.RIDER
    val (roleBadgeText, roleAccent) = when (message.senderRole) {
        OrderChatRole.CUSTOMER -> "Customer" to BlueAccent
        OrderChatRole.RESTAURANT -> "Restaurant" to OrangeSecondary
        OrderChatRole.RIDER -> "Rider" to SuccessGreen
    }

    val bubbleContainerColor = when (message.senderRole) {
        OrderChatRole.RIDER -> Color(0xFF153B2B)
        OrderChatRole.RESTAURANT -> Color(0xFF2B2214)
        OrderChatRole.CUSTOMER -> DarkCard
    }

    val bubbleShape = if (isMine) {
        RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 4.dp, bottomEnd = 14.dp)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = bubbleShape,
            color = bubbleContainerColor,
            border = BorderStroke(1.dp, roleAccent.copy(alpha = 0.35f)),
            modifier = Modifier
                .widthIn(max = 290.dp)
                .testTag("order_chat_bubble_${message.id}")
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = roleAccent.copy(alpha = 0.22f)
                    ) {
                        Text(
                            text = roleBadgeText,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = roleAccent,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = message.senderName,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = roleAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = message.text,
                    fontSize = 13.sp,
                    color = TextPrimary
                )

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = message.timeFormatted,
                        fontSize = 10.sp,
                        color = TextSecondary
                    )
                    if (isMine) {
                        Icon(
                            imageVector = Icons.Default.DoneAll,
                            contentDescription = "Sent",
                            tint = SuccessGreen,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }
    }
}
