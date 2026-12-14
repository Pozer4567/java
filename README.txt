Repair Shop API
Учебное Spring Boot 4 (JDK 25) приложение для приёма устройств в ремонт, отслеживания очереди, отчётности по загрузке и выгрузки отчёта в CSV.

Сборка, тесты и запуск
# Сборка проекта и запуск всех автотестов (UnitTests + SpringTests)
mvn verify

# Запуск приложения с настройками из application.yml
mvn spring-boot:run


Подготовка демоданных
Демоданные загружаются автоматически при старте приложения через @Bean ApplicationRunner demoData в RepairApplication.java:

Мастера: 1 (Alexey Ivanov), 2 (Maria Petrova).

Заявка 1: MacBook Pro 14 — приоритет URGENT, статус RECEIVED (доступна для назначения).

Заявка 2: iPhone 15 — приоритет NORMAL, статус IN_PROGRESS (назначен мастер 1).

Заявка 3: ThinkPad X1 — приоритет URGENT, статус READY (мастер 2, ремонт завершён).


Просмотр очереди и фильтрация:
# Вся очередь (URGENT перед NORMAL, затем по времени приёма)
curl http://localhost:8080/tickets

# Фильтрация по статусу и приоритету одновременно
curl "http://localhost:8080/tickets?status=RECEIVED&priority=URGENT"


Цепочка HTTP-запросов от приёма до выдачи

# 1. Приём устройства (вернёт 201 Created, заголовок Location: /tickets/4 и id=4)
curl -i -X POST http://localhost:8080/tickets \
  -H "Content-Type: application/json" \
  -d '{"deviceName":"Sony WH-1000XM5","issueDescription":"No left channel","priority":"URGENT"}'

# 2. Чтение созданной заявки
curl http://localhost:8080/tickets/4

# 3. Назначение мастера (RECEIVED -> IN_PROGRESS)
curl -X PATCH http://localhost:8080/tickets/4/status \
  -H "Content-Type: application/json" \
  -d '{"status":"IN_PROGRESS","technicianId":1}'

# 4. Завершение ремонта (IN_PROGRESS -> READY)
curl -X PATCH http://localhost:8080/tickets/4/status \
  -H "Content-Type: application/json" \
  -d '{"status":"READY","resolution":"Soldered driver wire"}'

# 5. Выдача клиенту (READY -> ISSUED)
curl -X PATCH http://localhost:8080/tickets/4/status \
  -H "Content-Type: application/json" \
  -d '{"status":"ISSUED"}'


Пример отказа (Problem Details)

Попытка повторно выдать уже выданную заявку вернёт 409 Conflict с полем "code": "INVALID_TRANSITION":

curl -i -X PATCH http://localhost:8080/tickets/4/status \
  -H "Content-Type: application/json" \
  -d '{"status":"ISSUED"}'


Переопределение YAML без пересборки
Остановить запущенный сервер и запустить с переопределением repair.sla.urgent на 4h вместо 8h:
mvn spring-boot:run -Dspring-boot.run.arguments="--repair.sla.urgent=4h"


Проверка (у новой срочной заявки разница между createdAt и dueAt составит ровно 4 часа):

curl -X POST http://localhost:8080/tickets \
  -H "Content-Type: application/json" \
  -d '{"deviceName":"Test","issueDescription":"Test","priority":"URGENT"}'


Модуль «Файлы»: отчёт о загрузке и выгрузка в CSV

# JSON-отчёт о загрузке (количество по всем 4 статусам + просроченные)
curl http://localhost:8080/reports/workload

# Выгрузка отчёта в CSV (каталог задаётся в application.yml: repair.report-dir)
curl -X POST http://localhost:8080/reports/workload/export

# Просмотр созданного файла
cat reports/workload-report.csv


Формат workload-report.csv: кодировка UTF-8, разделитель — запятая, публикация через временный файл и атомарное перемещение (ATOMIC_MOVE):

metric,value
RECEIVED,1
IN_PROGRESS,1
READY,1
ISSUED,1
OVERDUE,0
