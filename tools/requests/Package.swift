// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "requests",
    platforms: [.macOS(.v15)],
    dependencies: [.package(name: "HealthLogCore", path: "ios")],
    targets: [
        .executableTarget(
            name: "requests",
            dependencies: [.product(name: "HealthLogCore", package: "HealthLogCore")],
            swiftSettings: [.swiftLanguageMode(.v5)]
        )
    ]
)
