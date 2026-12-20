package com.saifu.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AttachMoney
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Redeem
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.saifu.android.ui.theme.parseHexColor
import com.saifu.domain.model.AccountType

object IconRegistry {

    fun iconFor(key: String): ImageVector = when (key) {
        // Expense & Income categories
        "food" -> Icons.Rounded.Restaurant
        "transport" -> Icons.Rounded.DirectionsBus
        "shopping" -> Icons.Rounded.ShoppingBag
        "daily" -> Icons.Rounded.ShoppingCart
        "housing" -> Icons.Rounded.Home
        "entertainment" -> Icons.Rounded.SportsEsports
        "medical" -> Icons.Rounded.LocalHospital
        "education" -> Icons.Rounded.School
        "phone" -> Icons.Rounded.PhoneAndroid
        "travel" -> Icons.Rounded.Flight
        "gift" -> Icons.Rounded.CardGiftcard
        "coffee" -> Icons.Rounded.LocalCafe
        "pet" -> Icons.Rounded.Pets
        "fitness" -> Icons.Rounded.FitnessCenter
        "child" -> Icons.Rounded.ChildCare
        "salary" -> Icons.Rounded.Work
        "bonus" -> Icons.Rounded.Redeem
        "investment" -> Icons.AutoMirrored.Rounded.TrendingUp
        "parttime" -> Icons.Rounded.AttachMoney
        "redpacket" -> Icons.Rounded.CardGiftcard
        "other_income" -> Icons.Rounded.Savings
        // Accounts
        "wechat" -> Icons.Rounded.ChatBubble
        "alipay" -> Icons.Rounded.AccountBalanceWallet
        "bank" -> Icons.Rounded.AccountBalance
        "cash" -> Icons.Rounded.Payments
        "credit_card" -> Icons.Rounded.CreditCard
        "wallet" -> Icons.Rounded.AccountBalanceWallet
        "savings" -> Icons.Rounded.Savings
        "transfer" -> Icons.Rounded.SwapHoriz
        "refund" -> Icons.Rounded.Replay
        else -> Icons.Rounded.Category
    }

    val categoryIconKeys: List<Pair<String, String>> = listOf(
        "food" to "餐饮",
        "coffee" to "咖啡",
        "transport" to "交通",
        "shopping" to "购物",
        "daily" to "日用",
        "housing" to "住房",
        "entertainment" to "娱乐",
        "medical" to "医疗",
        "education" to "学习",
        "phone" to "通讯",
        "travel" to "旅行",
        "gift" to "礼物",
        "pet" to "宠物",
        "fitness" to "运动",
        "child" to "育儿",
        "salary" to "工资",
        "bonus" to "奖金",
        "investment" to "理财",
        "parttime" to "兼职",
        "other" to "其他"
    )

    val accountIconKeys: List<Pair<String, String>> = listOf(
        "wechat" to "微信",
        "alipay" to "支付宝",
        "bank" to "银行",
        "cash" to "现金",
        "credit_card" to "信用",
        "wallet" to "钱包",
        "savings" to "储蓄",
        "investment" to "投资"
    )

    val colorHexPalette: List<String> = listOf(
        "#0F766E", "#10B981", "#0EA5E9", "#3B82F6", "#6366F1", "#8B5CF6",
        "#EC4899", "#F43F5E", "#EF4444", "#F97316", "#F59E0B", "#64748B"
    )

    fun accountTypeLabel(type: AccountType): String = when (type) {
        AccountType.CASH -> "现金"
        AccountType.DEBIT_CARD -> "储蓄卡"
        AccountType.DIGITAL_WALLET -> "电子钱包"
        AccountType.CREDIT_CARD -> "信用卡"
        AccountType.INVESTMENT -> "投资账户"
        AccountType.OTHER -> "其他账户"
    }
}

@Composable
fun IconBadge(
    iconKey: String,
    colorHex: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    filled: Boolean = false
) {
    val tint = parseHexColor(colorHex)
    val bgColor = if (filled) tint else tint.copy(alpha = 0.14f)
    val fgColor = if (filled) Color.White else tint
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = IconRegistry.iconFor(iconKey),
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(iconSize)
        )
    }
}
