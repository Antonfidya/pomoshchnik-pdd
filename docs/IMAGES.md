# Иллюстрации приложения

Сцены разделов, обложки тем и машины сверху сделаны 1 января 2027 года нейросетями через Syntx AI. Почти все — модель Muse Image 2, сцена «Остановил инспектор» — GPT Image 2.6 Flare. Люди, машины и места вымышленные.

| Где | Файлы |
| --- | --- |
| Разделы приложения | `app/src/main/res/drawable-nodpi/` — `home`, `consultant`, `inspector`, `profile`, `guide`, `emergency` |
| Разделы дела о ДТП | `app/src/main/assets/case/` |
| Обложки 29 тем учебника | `app/src/main/assets/learn/covers/<id темы>.webp` |
| Вид сверху для анимаций | `crash_road`, `crash_car_*`, `top_*` в `drawable-nodpi/` |

## Общий стиль

Реалистичный кадр в духе современной автомобильной игры: закатный свет, отражения, бирюзовые и янтарные акценты. Сквозной герой — бирюзовый хэтчбек. Формат 2:1, главное в средней полосе кадра, без надписей и приборов.

Начало каждого запроса: «Photorealistic cinematic render in the style of a modern AAA driving game, ray-traced reflections, crisp detail, warm golden-hour sunlight, rich teal and amber accents». Конец: «Blank licence plates, plain surfaces without lettering or road signs, clean image without interface elements».

## Правила

- Кадр проверяется по ПДД до того, как попадёт в приложение: правостороннее движение, руль слева, остановка до «зебры», знак аварийной остановки на расстоянии, люди пристёгнуты.
- Дорожные знаки нейросеть не рисует. Они берутся из `assets/reference/signs`.
- Схемы проезда строит программа по точным координатам, с нейросети в них только вид машин и людей. Поэтому порядок проезда остаётся проверяемым тестами.
- Логотипы марок убираются.
- Папка `assets/learn/pictures` закрыта в `.gitignore`: она была для экзаменационных рисунков без лицензии. Обложки лежат в `covers`.
