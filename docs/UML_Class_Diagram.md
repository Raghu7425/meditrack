# UML Class Diagram

The diagrams use [Mermaid](https://mermaid.js.org/), which GitHub renders directly. Getters, setters and
private helpers are omitted for readability; see the JavaDoc (`docs/javadoc/index.html`) for full signatures.

## Domain model (entities, enums, interfaces)

```mermaid
classDiagram
    direction TB

    class Identifiable {
        <<interface>>
        +getId() String
    }
    class Payable {
        <<interface>>
        +getAmountDue() BigDecimal
        +pay(PaymentMethod)
        +isPaid() boolean
        +getPaymentStatus() String
    }

    class Person {
        <<abstract>>
        -String id
        -String name
        -int age
        -String phone
        -String email
        -int minimumAge
        +getRole() String*
        #describeRoleDetails() String*
        +toDisplayString() String
        +clone() Person
    }
    class Doctor {
        -Specialization specialization
        -BigDecimal consultationFee
        -int yearsOfExperience
        +getRole() String
        +clone() Doctor
    }
    class Patient {
        -List~String~ medicalHistory
        +isSeniorCitizen() boolean
        +addMedicalHistory(String)
        +clone() Patient
        +shallowCopy() Patient
    }
    class Appointment {
        -String id
        -LocalDateTime dateTime
        -String reason
        -AppointmentStatus status
        +cancel()
        +complete()
        +reschedule(LocalDateTime)
        +overlaps(LocalDateTime, LocalDateTime) boolean
        +clone() Appointment
        +compareTo(Appointment) int
    }
    class Bill {
        -String id
        -String appointmentId
        -BigDecimal consultationFee
        -BigDecimal discount
        -BigDecimal tax
        -BigDecimal totalAmount
        -String pricingPolicy
        -boolean paid
        +builder() Builder$
        +pay(PaymentMethod)
        +toSummary() BillSummary
        +toInvoiceString() String
    }
    class BillBuilder["Bill.Builder"] {
        +id(String) Builder
        +appointment(Appointment) Builder
        +consultationFee(BigDecimal) Builder
        +discount(BigDecimal) Builder
        +tax(BigDecimal) Builder
        +build() Bill
    }
    class BillSummary {
        <<immutable>>
        -String billId
        -BigDecimal totalAmount
        -boolean paid
        -List~String~ lineItems
        +withPaid(boolean) BillSummary
    }
    class Specialization {
        <<enumeration>>
        GENERAL_MEDICINE
        CARDIOLOGY
        DERMATOLOGY
        NEUROLOGY
        ORTHOPEDICS
        PEDIATRICS
        ENT
        GYNECOLOGY
    }
    class AppointmentStatus {
        <<enumeration>>
        CONFIRMED
        CANCELLED
        COMPLETED
    }
    class PaymentMethod {
        <<enumeration>>
        CASH
        CARD
        UPI
        INSURANCE
    }

    Identifiable <|.. Person
    Identifiable <|.. Appointment
    Identifiable <|.. Bill
    Payable <|.. Bill
    Person <|-- Doctor
    Person <|-- Patient
    Appointment --> "1" Patient
    Appointment --> "1" Doctor
    Appointment --> AppointmentStatus
    Doctor --> Specialization
    Bill ..> Appointment : created from
    Bill --> PaymentMethod
    Bill ..> BillSummary : creates
    BillBuilder ..> Bill : builds
```

## Services, patterns and infrastructure

```mermaid
classDiagram
    direction LR

    class Main {
        +main(String[])$
        +run()
        +loadData()
        +seedSampleData()
    }
    class Searchable~T~ {
        <<interface>>
        +search(String) List~T~
        +searchFirst(String) Optional~T~
    }
    class PatientService {
        +registerPatient(...) Patient
        +getPatient(String) Patient
        +search(String) List~Patient~
        +search(int) List~Patient~
        +search(int, int) List~Patient~
        +updateContact(String, String, String) Patient
        +removePatient(String) Patient
    }
    class DoctorService {
        +registerDoctor(...) Doctor
        +getDoctor(String) Doctor
        +search(String) List~Doctor~
        +search(Specialization) List~Doctor~
        +searchByFeeRange(BigDecimal, BigDecimal) List~Doctor~
        +updateConsultationFee(String, BigDecimal) Doctor
    }
    class AppointmentService {
        -List~AppointmentObserver~ observers
        +bookAppointment(...) Appointment
        +rescheduleAppointment(String, LocalDateTime) Appointment
        +cancelAppointment(String) Appointment
        +completeAppointment(String) Appointment
        +findNextAvailableSlot(String, LocalDateTime) Optional
        +addObserver(AppointmentObserver)
    }
    class BillingService {
        +generateBill(String) Bill
        +payBill(String, PaymentMethod) Bill
        +getBillSummary(String) BillSummary
    }
    class AnalyticsService {
        +appointmentsByStatus() Map
        +totalRevenue() BigDecimal
        +busiestDoctor() Optional
        +buildReport() String
    }
    class PersistenceService {
        +saveAll()
        +loadAll() LoadReport
        +backup() Path
        +restore(Path) LoadReport
    }
    class AppointmentObserver {
        <<interface>>
        +onAppointmentEvent(Event, Appointment)
    }
    class NotificationService
    class BillingStrategy {
        <<interface>>
        +calculateDiscount(BigDecimal) BigDecimal
        +getName() String
    }
    class PercentageDiscountStrategy {
        <<abstract>>
    }
    class StandardBillingStrategy
    class SeniorCitizenBillingStrategy
    class FollowUpBillingStrategy
    class BillFactory {
        +selectStrategy(Patient, BigDecimal, boolean) BillingStrategy$
        +createBill(String, Appointment, boolean) Bill$
    }
    class DataStore~T~ {
        -ConcurrentHashMap items
        +add(T) T
        +findById(String) Optional~T~
        +findAll() List~T~
        +findAll(Predicate) List~T~
        +remove(String) boolean
    }
    class IdGenerator {
        <<singleton>>
        +getInstance() IdGenerator$
        +nextId(String) String
        +syncWith(String, Collection)
    }
    class AIHelper {
        <<utility>>
        +analyzeSymptoms(String) SymptomAnalysis$
        +recommendDoctors(SymptomAnalysis, Collection) List$
        +suggestNextSlot(LocalDateTime, Predicate) Optional$
    }
    class Validator {
        <<utility>>
    }
    class DateUtil {
        <<utility>>
    }
    class CSVUtil {
        <<utility>>
    }
    class SerializationUtil {
        <<utility>>
    }

    Main --> PatientService
    Main --> DoctorService
    Main --> AppointmentService
    Main --> BillingService
    Main --> AnalyticsService
    Main --> PersistenceService

    Searchable <|.. PatientService
    Searchable <|.. DoctorService
    AppointmentService --> PatientService
    AppointmentService --> DoctorService
    AppointmentService o-- AppointmentObserver : notifies
    AppointmentObserver <|.. NotificationService
    BillingService --> AppointmentService
    BillingService ..> BillFactory
    BillFactory ..> BillingStrategy
    BillingStrategy <|.. StandardBillingStrategy
    BillingStrategy <|.. PercentageDiscountStrategy
    PercentageDiscountStrategy <|-- SeniorCitizenBillingStrategy
    PercentageDiscountStrategy <|-- FollowUpBillingStrategy
    AnalyticsService --> PatientService
    AnalyticsService --> DoctorService
    AnalyticsService --> AppointmentService
    AnalyticsService --> BillingService

    PatientService --> DataStore
    DoctorService --> DataStore
    AppointmentService --> DataStore
    BillingService --> DataStore
    PersistenceService --> DataStore
    PersistenceService ..> CSVUtil
    PersistenceService ..> SerializationUtil
    PatientService ..> IdGenerator
    AppointmentService ..> AIHelper
    AppointmentService ..> Validator
    AIHelper ..> DateUtil
```

## Appointment life cycle

```mermaid
stateDiagram-v2
    [*] --> CONFIRMED : bookAppointment()
    CONFIRMED --> CONFIRMED : rescheduleAppointment()
    CONFIRMED --> CANCELLED : cancelAppointment()
    CONFIRMED --> COMPLETED : completeAppointment()
    COMPLETED --> COMPLETED : generateBill() / payBill()
    CANCELLED --> [*]
    COMPLETED --> [*]
```
