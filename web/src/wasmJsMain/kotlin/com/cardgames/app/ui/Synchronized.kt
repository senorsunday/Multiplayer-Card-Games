package com.cardgames.app.ui

/**
 * The shared screens use `@Synchronized` for small caches. On Android that is `kotlin.jvm.Synchronized`;
 * the browser is single-threaded, so here the annotation is a no-op marker in the same package.
 */
@Target(AnnotationTarget.FUNCTION)
annotation class Synchronized
