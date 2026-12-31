pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "PILLBOX"

include(":app")

// 公共层：共享契约（模型 / 接口）、设计系统、测试替身
include(":core:model")
include(":core:data")
include(":core:designsystem")
include(":core:healthui")
include(":core:testing")

// 业务模块：每个模块拥有自己的可变状态与写操作
include(":feature:today")
include(":feature:medbox")
include(":feature:period")
include(":feature:focus")
