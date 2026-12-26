package com.trackit.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.trackit.Direction
import com.trackit.ui.UiState

private fun monthOf(ts: Long): Pair<Int, Int> {
    val c = java.util.Calendar.getInstance()
    c.timeInMillis = ts
    return Pair(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH))
}

@Composable
fun InsightsScreen(state: UiState) {
    val nowMonth = monthOf(System.currentTimeMillis())
    val monthly = state.transactions.filter { monthOf(it.occurredAt) == nowMonth }
    val monthlyDebit = monthly.filter { it.direction == Direction.DEBIT }.sumOf { it.amount }
    val monthlyCredit = monthly.filter { it.direction == Direction.CREDIT }.sumOf { it.amount }
    val top = state.transactions.groupingBy { it.merchant }.eachCount().entries.sortedByDescending { it.value }.take(5)

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Monthly spent: ₹%.2f".format(monthlyDebit))
        Text("Monthly received: ₹%.2f".format(monthlyCredit))
        Text("Top merchants:")
        top.forEach { e -> Text("${e.key}: ${e.value}") }
    }
}
