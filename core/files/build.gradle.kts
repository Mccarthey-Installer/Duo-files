plugins { kotlin("jvm") }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies { implementation("net.lingala.zip4j:zip4j:2.11.5"); testImplementation("junit:junit:4.13.2") }
tasks.test { environment("LC_ALL", "C.UTF-8"); systemProperty("file.encoding", "UTF-8") }
