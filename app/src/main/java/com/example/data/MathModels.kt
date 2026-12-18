package com.example.data

data class SolutionStep(
    val title: String,
    val explanation: String,
    val expression: String?,
)

data class MathSolution(
    val problemStatement: String,
    val steps: List<SolutionStep>,
    val finalAnswer: String,
    val keyConcept: String?,
)

sealed interface SolveUiState {
    data object Idle : SolveUiState
    data class Loading(val hasReceivedOutput: Boolean = false) : SolveUiState
    data class Success(val solution: MathSolution) : SolveUiState
    data class Error(val message: String) : SolveUiState
}
