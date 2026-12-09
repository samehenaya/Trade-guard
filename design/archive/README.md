# Archive of the old look

`v0.5.19/` holds the app's styles and icons exactly as shipped in 0.5.19, before the redesign:
- `ui/Ui.kt` (old colour palette and component helpers)
- `drawable/` (old launcher logo, notification icon and all vector icons)

Restore the old look at any stage:

    cp design/archive/v0.5.19/ui/Ui.kt app/src/main/java/com/tradeguard/app/ui/Ui.kt
    cp design/archive/v0.5.19/drawable/*.xml app/src/main/res/drawable/
