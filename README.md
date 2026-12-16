# ЭлектроПроект — Android MVP

Исходный проект Android-приложения на Kotlin и Jetpack Compose.

## Сборка APK

GitHub Actions workflow расположен в `.github/workflows/build-apk.yml`. После push в `main` он собирает debug APK и публикует его как artifact `ElektroProekt-debug-apk`.

Сейчас это ранний MVP: конструктор электрощита, базовая ведомость и простой 2D-план. 3D, инженерные проверки, полноценная трассировка и AI API пока не реализованы.
