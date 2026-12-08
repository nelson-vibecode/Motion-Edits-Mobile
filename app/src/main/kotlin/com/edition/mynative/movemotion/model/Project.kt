package com.edition.mynative.movemotion

data class Project(
    val id: String,
    val name: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val layerSeconds: Int,
    val background: Int,
    val createdAt: Long,
    val updatedAt: Long
)
