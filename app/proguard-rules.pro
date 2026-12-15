# MapLibre, las corrutinas, Ktor y kotlinx.serialization traen sus propias reglas.
# Ktor menciona clases de la JVM que Android no tiene (las usa sólo en servidor).
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn io.ktor.util.debug.**
