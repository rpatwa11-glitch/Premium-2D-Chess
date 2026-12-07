
# Wooden Chess

A Premium 2D Wooden Chess Game for Android.

## Game Modes

1. Computer vs Player
   - Easy
   - Medium
   - Hard

2. Player vs Player
   - Local Offline Multiplayer

3. Wi-Fi Multiplayer
   - One phone hosts a game and advertises it with Android Network Service Discovery
   - The other phone automatically searches for nearby Wooden Chess hosts
   - The guest automatically connects when a host is discovered; no IP address, PIN or Connect tap is required
   - Both phones must already be on the same Wi-Fi network or phone hotspot
   - Host plays White; guest plays Black, with each player's pieces at the bottom
   - Moves, restart and draw claims are synchronized locally
   - Host remains available after a guest disconnects; guest automatically searches and reconnects again
   - Failed connection attempts retry automatically
   - Reconnection restores the host's legal move history and both clocks
   - Host-only heartbeat replies reduce simultaneous ping traffic; a longer 60-second silence threshold tolerates hotspot pauses
   - A temporary Wi-Fi low-latency lock and CPU wake lock are held only while the LAN session is active
   - Disconnect messages retain the socket-level reason for diagnosis
   - Both phones must run the same app version and should avoid VPNs and guest networks with client isolation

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
- Android SDK
- GitHub Actions

## Package Name

com.woodenchess.game
