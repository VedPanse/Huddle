// swift-tools-version: 5.7
import PackageDescription

let package = Package(
    name: "HuddleNearbyBridge",
    platforms: [.macOS(.v10_15)],
    products: [.executable(name: "huddle-nearby-bridge", targets: ["HuddleNearbyBridge"])],
    dependencies: [
        .package(
            url: "https://github.com/google/nearby.git",
            revision: "a2ba4a485152f4ea648e56ab09d4a1a27311487b"
        )
    ],
    targets: [
        .executableTarget(
            name: "HuddleNearbyBridge",
            dependencies: [.product(name: "NearbyConnections", package: "nearby")],
            linkerSettings: [
                .linkedFramework("CoreBluetooth"),
                .linkedFramework("CoreLocation"),
                .linkedFramework("CoreWLAN"),
                .linkedFramework("Network")
            ]
        )
    ]
)
