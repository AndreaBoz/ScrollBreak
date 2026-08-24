# Il servizio di accessibilità è istanziato dal sistema tramite il manifest:
# lo si tiene esplicitamente per sicurezza, insieme al suo nome.
-keep class com.andreabozzali.scrollbreak.ScrollBreakAccessibilityService { *; }

# Compose e Kotlin non richiedono regole aggiuntive: le portano con sé.
