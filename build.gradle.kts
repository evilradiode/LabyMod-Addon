import net.labymod.labygradle.common.internal.labymod.addon.model.AddonPermission

plugins {
    id("net.labymod.labygradle")
    id("net.labymod.labygradle.addon")
}

val versions = providers.gradleProperty("net.labymod.minecraft-versions").get().split(";")

group = "de.evilradio"
version = providers.environmentVariable("VERSION").getOrElse("2.0.1")

labyMod {
    defaultPackageName = "de.evilradio" //change this to your main package name (used by all modules)

    minecraft {
        registerVersion(versions.toTypedArray()) {
            runs {
                getByName("client") {
                    // When the property is set to true, you can log in with a Minecraft account
                    devLogin = true
                }
            }
        }
    }

    addonInfo {
        namespace = "evilradio"
        displayName = "Evil-Radio"
        author = "Evil-Radio Team"
        description = "Ein Radio-Addon für LabyMod 4"
        minecraftVersion = "*"
        version = rootProject.version.toString()
        permission(AddonPermission.EXTERNAL_SERVERS_GET, AddonPermission.EXTERNAL_SERVERS_ACCESS)
    }
}

subprojects {
    plugins.apply("net.labymod.labygradle")
    plugins.apply("net.labymod.labygradle.addon")

    group = rootProject.group
    version = rootProject.version

    extensions.findByType(JavaPluginExtension::class.java)?.apply {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}