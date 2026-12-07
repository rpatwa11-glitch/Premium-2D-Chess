
# Wooden Chess

A Premium 2D Wooden Chess Game for Android.

## Game Modes

1. Computer vs Player
   - Easy
   - Medium
   - Hard

2. Player vs Player
   - Local Offline Multiplayer

3. Nearby Multiplayer
   - Uses Google Nearby Connections for offline peer-to-peer discovery and communication
   - One phone advertises a game; the other automatically discovers and requests connection
   - No IP address, port, PIN, hotspot configuration or manual Connect action
   - Bluetooth and Wi-Fi must be enabled on both phones
   - Internet access is not required; Google Play services must be available
   - Host plays White; guest plays Black, with each player's pieces at the bottom
   - Moves, restart, draw claims and reconnect state synchronization are transferred as small encrypted byte payloads
   - The Nearby Connections API manages the Bluetooth / BLE / Wi-Fi transport and connection lifecycle
   - Both phones must run the same app version

## Time Controls

- 5 Minutes
- 10 Minutes
- 15 Minutes

## Features

- Premium wooden chess board
- Elegant 2D chess pieces
- Complete chess rules
- Offline gameplay
- Chess clock
- Undo and Restart
- Checkmate and Draw detection
- Pawn promotion
- Castling and En Passant
- Soft sage / charcoal colour palette
- Green highlight on the destination square of the latest move

## Technology

- Kotlin
- Jetpack Compose
- Google Play services Nearby Connections
- Android SDK
- GitHub Actions

## Package Name

com.woodenchess.game
