// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "overview",
    platforms: [.macOS(.v15)],
    dependencies: [.package(name: "HealthLogCore", path: "ios")],
    targets: [
        .executableTarget(
            name: "overview",
            dependencies: [.product(name: "HealthLogCore", package: "HealthLogCore")],
            swiftSettings: [.swiftLanguageMode(.v5)]
        )
    ]
)
