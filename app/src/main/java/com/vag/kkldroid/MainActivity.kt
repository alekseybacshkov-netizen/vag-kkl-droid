package com.vag.kkldroid

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.InputType
import android.text.method.ScrollingMovementMethod
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.*
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity() {

    private val ACTION_USB_PERMISSION = "com.vag.kkldroid.USB_PERMISSION"
    private var usbPort: UsbSerialPort? = null
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private var btSocket: BluetoothSocket? = null
    private var btIn: InputStream? = null
    private var btOut: OutputStream? = null
    private var isBluetoothMode = false
    private lateinit var spinnerAdapterType: Spinner
    private lateinit var tvSavedBtDevice: TextView
    private var isConnectedToEcu = false
    private var activeProtocol = ""
    private var kwp2000TargetAddr = 0x10
    private var kwp1281Seq = 0x01
    private var selectedEngineProfile = "AEB" // Автоопределяется после подключения ("AEB" или "AWM")

    private var keepAliveJob: Job? = null
    private var pollingJob: Job? = null
    private var fastBoostJob: Job? = null
    private val isBusy = AtomicBoolean(false)
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private lateinit var viewDotStatus: View
    private lateinit var tvStatus: TextView
    private lateinit var tvEcuInfo: TextView
    private lateinit var spinnerModule: Spinner

    private lateinit var screenDtcOverlay: LinearLayout
    private lateinit var screenLiveOverlay: LinearLayout
    private lateinit var screenLoggerOverlay: LinearLayout
    private val selectedLogGroups = mutableListOf<Int>()
    private var isMultiLogging = false
    private var multiLogJob: Job? = null
    private val multiCsvRows = mutableListOf<String>()
    private lateinit var loggerQueueContainer: LinearLayout
    private lateinit var tvLoggerLivePreview: TextView
    private lateinit var btnMultiLogToggle: Button

    private lateinit var dtcListContainer: LinearLayout
    private lateinit var tvDtcSummary: TextView
    private var lastDtcReport = ""
    private var lastEcuFullReport = ""

    private lateinit var etGroup: EditText
    private lateinit var btnPollToggle: Button
    private lateinit var tvCellValues: List<TextView>
    private lateinit var tvCellLabels: List<TextView>
    private lateinit var tvCellNorms: List<TextView>
    private lateinit var tvOutput: TextView

    private lateinit var boostOverlay: LinearLayout
    private lateinit var tvBoostBigBar: TextView
    private lateinit var tvBoostPeakBar: TextView
    private lateinit var tvBoostReqAct: TextView
    private lateinit var tvBoostRpm: TextView
    private lateinit var tvHpMain: TextView
    private lateinit var tvHpPeak: TextView
    private lateinit var tvHpDetails: TextView
    private lateinit var pbBoostBar: ProgressBar
    private var maxBoostBar = -1.0
    private var maxRpm = 0.0
    private lateinit var tvBoostPeakRpm: TextView

    private val vagDtcDict = mapOf(
        // --- P-коды двигателя 1.8T AWM (Bosch ME7.5) ---
        "P0010" to "Регулятор фаз (N205): сбой электрической цепи",
        "P0011" to "Регулятор фаз: сдвиг в сторону раннего зажигания",
        "P0012" to "Регулятор фаз: сдвиг в сторону позднего зажигания",
        "P0030" to "Подогрев лямбда-зонда 1 (B1 S1): сбой цепи",
        "P0031" to "Подогрев лямбда-зонда 1 (B1 S1): КЗ на массу",
        "P0032" to "Подогрев лямбда-зонда 1 (B1 S1): КЗ на плюс",
        "P0036" to "Подогрев лямбда-зонда 2 (B1 S2): сбой цепи",
        "P0037" to "Подогрев лямбда-зонда 2 (B1 S2): КЗ на массу",
        "P0038" to "Подогрев лямбда-зонда 2 (B1 S2): КЗ на плюс",
        "P0101" to "ДМРВ (G70): выход сигнала за допустимые пределы",
        "P0102" to "ДМРВ (G70): низкий уровень сигнала",
        "P0103" to "ДМРВ (G70): высокий уровень сигнала",
        "P0106" to "Датчик давления наддува (G31): недостоверный сигнал",
        "P0107" to "Датчик давления наддува (G31): низкий уровень сигнала",
        "P0108" to "Датчик давления наддува (G31): высокий уровень сигнала",
        "P0112" to "Датчик температуры воздуха на впуске (G42): низкий сигнал",
        "P0113" to "Датчик температуры воздуха на впуске (G42): высокий сигнал",
        "P0116" to "Датчик температуры ОЖ (G62): недостоверный сигнал",
        "P0117" to "Датчик температуры ОЖ (G62): низкий уровень сигнала",
        "P0118" to "Датчик температуры ОЖ (G62): высокий уровень сигнала",
        "P0121" to "Потенциометр дроссельной заслонки (G69): недостоверный сигнал",
        "P0122" to "Потенциометр дроссельной заслонки (G69): низкий сигнал",
        "P0123" to "Потенциометр дроссельной заслонки (G69): высокий сигнал",
        "P0130" to "Лямбда-зонд 1 (B1 S1): сбой электрической цепи",
        "P0131" to "Лямбда-зонд 1 (B1 S1): низкое напряжение",
        "P0132" to "Лямбда-зонд 1 (B1 S1): высокое напряжение",
        "P0133" to "Лямбда-зонд 1 (B1 S1): медленный отклик",
        "P0134" to "Лямбда-зонд 1 (B1 S1): нет активности сигнала",
        "P0135" to "Подогрев лямбда-зонда 1: неисправность цепи",
        "P0136" to "Лямбда-зонд 2 (B1 S2): сбой электрической цепи",
        "P0140" to "Лямбда-зонд 2 (B1 S2): нет активности сигнала",
        "P0141" to "Подогрев лямбда-зонда 2: неисправность цепи",
        "P0170" to "Топливная коррекция (Банк 1): неисправность",
        "P0171" to "Смесь слишком бедная (Банк 1 — ищите подсос воздуха)",
        "P0172" to "Смесь слишком богатая (Банк 1)",
        "P0201" to "Форсунка цилиндра 1 (N30): неисправность цепи",
        "P0202" to "Форсунка цилиндра 2 (N31): неисправность цепи",
        "P0203" to "Форсунка цилиндра 3 (N32): неисправность цепи",
        "P0204" to "Форсунка цилиндра 4 (N33): неисправность цепи",
        "P0234" to "Передув турбины: превышен верхний предел наддува",
        "P0236" to "Датчик давления наддува (G31): недостоверный сигнал",
        "P0237" to "Датчик давления наддува (G31): слишком низкий сигнал",
        "P0238" to "Датчик давления наддува (G31): слишком высокий сигнал",
        "P0243" to "Клапан ограничения наддува (N75): обрыв или КЗ",
        "P0245" to "Клапан ограничения наддува (N75): КЗ на массу",
        "P0246" to "Клапан ограничения наддува (N75): КЗ на плюс",
        "P0299" to "Недодув турбины: давление ниже заданного",
        "P0300" to "Обнаружены множественные пропуски воспламенения",
        "P0301" to "Пропуски воспламенения: цилиндр 1",
        "P0302" to "Пропуски воспламенения: цилиндр 2",
        "P0303" to "Пропуски воспламенения: цилиндр 3",
        "P0304" to "Пропуски воспламенения: цилиндр 4",
        "P0321" to "ДПКВ (G28): недостоверный сигнал",
        "P0322" to "ДПКВ (G28): нет сигнала",
        "P0327" to "Датчик детонации 1 (G61): низкий уровень сигнала",
        "P0328" to "Датчик детонации 1 (G61): высокий уровень сигнала",
        "P0332" to "Датчик детонации 2 (G66): низкий уровень сигнала",
        "P0340" to "ДПРВ (G40): неисправность цепи",
        "P0341" to "ДПРВ (G40): недостоверный сигнал (проверьте метки ГРМ)",
        "P0342" to "ДПРВ (G40): низкий уровень сигнала",
        "P0343" to "ДПРВ (G40): высокий уровень сигнала",
        "P0351" to "Катушка зажигания 1: сбой первичной/вторичной цепи",
        "P0352" to "Катушка зажигания 2: сбой первичной/вторичной цепи",
        "P0353" to "Катушка зажигания 3: сбой первичной/вторичной цепи",
        "P0354" to "Катушка зажигания 4: сбой первичной/вторичной цепи",
        "P0411" to "Система вторичного воздуха (СВВ): неправильный поток",
        "P0413" to "Клапан подачи вторичного воздуха (N112): обрыв цепи",
        "P0414" to "Клапан подачи вторичного воздуха (N112): КЗ",
        "P0418" to "Система вторичного воздуха: сбой цепи реле (J299)",
        "P0420" to "Эффективность катализатора ниже порога (Банк 1)",
        "P0441" to "Система вентиляции бака EVAP: неверный поток",
        "P0442" to "Система вентиляции бака EVAP: обнаружена малая утечка",
        "P0444" to "Клапан адсорбера EVAP (N80): обрыв цепи",
        "P0455" to "Система вентиляции бака EVAP: обнаружена большая утечка",
        "P0501" to "Датчик скорости автомобиля (G22): недостоверный сигнал",
        "P0506" to "Холостой ход: обороты ниже номинальных",
        "P0507" to "Холостой ход: обороты выше номинальных",
        "P0562" to "Бортовое напряжение: слишком низкое",
        "P0563" to "Бортовое напряжение: слишком высокое",
        "P0571" to "Выключатель стоп-сигналов (F): недостоверный сигнал",
        "P0601" to "ЭБУ двигателя: ошибка контрольной суммы памяти (ROM)",
        "P0638" to "Привод дроссельной заслонки (J338): недостоверный сигнал",
        "P1114" to "Внутреннее сопротивление лямбда-зонда 2 слишком велико",
        "P1127" to "Переобогащение смеси под нагрузкой (Мультипликатив)",
        "P1128" to "Переобеднение смеси под нагрузкой (Мультипликатив)",
        "P1136" to "Переобеднение смеси на холостом ходу (Аддитив)",
        "P1137" to "Переобогащение смеси на холостом ходу (Аддитив)",
        "P1296" to "Система охлаждения: неисправность (термостат / ДТОЖ G62)",
        "P1297" to "Падение давления между турбиной и дросселем (проверьте байпас/патрубки)",
        "P1338" to "Ряд 1, датчик положения распредвала (G40): обрыв или КЗ на плюс",
        "P1340" to "ДПКВ (G28) и ДПРВ (G40): несоответствие сигналов (растяжение цепи/ремень)",
        "P1425" to "Клапан вентиляции бака (N80): КЗ на массу",
        "P1426" to "Клапан вентиляции бака (N80): обрыв цепи",
        "P1432" to "Клапан вторичного воздуха (N112): обрыв цепи",
        "P1433" to "Реле насоса вторичного воздуха (J299): обрыв цепи",
        "P1479" to "Вакуумная система усилителя тормозов: механическая неисправность",
        "P1542" to "Датчик угла поворота дроссельной заслонки (G187): недостоверный сигнал",
        "P1545" to "Управление дроссельной заслонки: сбой в работе",
        "P1555" to "Давление наддува: превышен верхний предел",
        "P1556" to "Регулятор наддува: выход за нижний предел (Недодув)",
        "P1557" to "Регулятор наддува: выход за верхний предел (Передув)",
        "P1570" to "Блокировка блока управления двигателем (Иммобилайзер)",
        "P1602" to "Низкое напряжение на клемме 30 (отключался АКБ)",
        "P1636" to "Шина данных CAN: нет сообщения от блока подушек Airbag",
        "P1649" to "Шина данных CAN: нет сообщения от блока ABS",
        // --- 5-значные коды VAG (KWP1281: Приборка, ABS, АКПП, Airbags, Комфорт, AEB) ---
        "00283" to "ABS: Датчик частоты вращения переднего левого колеса (G47)",
        "00285" to "ABS: Датчик частоты вращения переднего правого колеса (G45)",
        "00287" to "ABS: Датчик частоты вращения заднего правого колеса (G44)",
        "00290" to "ABS: Датчик частоты вращения заднего левого колеса (G46)",
        "00293" to "АКПП: Многофункциональный переключатель (F125)",
        "00297" to "АКПП: Датчик скорости движения (G38)",
        "00301" to "ABS: Насос обратной подачи (V39)",
        "00515" to "G40 - Датчик Холла (ДПРВ)",
        "00525" to "G39 - Лямбда-зонд",
        "00526" to "Выключатель стоп-сигналов (F)",
        "00532" to "Напряжение питания B+ (низкое или высокое)",
        "00543" to "Превышено максимальное число оборотов двигателя",
        "00561" to "Адаптация состава смеси: выход за пределы (AEB)",
        "00562" to "Датчик температуры и уровня масла в поддоне (G266)",
        "00588" to "Airbag: Пиропатрон подушки водителя (N95)",
        "00589" to "Airbag: Пиропатрон подушки переднего пассажира (N131)",
        "00595" to "Airbag: Сохранены данные об ударе (Crash Data)",
        "00652" to "АКПП: Контроль включения передач (пробуксовка)",
        "00668" to "Бортовое напряжение клеммы 30",
        "00771" to "Датчик уровня топлива (G): обрыв или КЗ на плюс",
        "00778" to "ESP: Датчик угла поворота рулевого колеса (G85)",
        "00779" to "Датчик температуры наружного воздуха (G17)",
        "00792" to "Климат: Датчик давления хладагента (F129)",
        "00849" to "Контакт S выключателя зажигания и стартера (D)",
        "00928" to "Комфорт: Привод центрального замка двери водителя (F220)",
        "00929" to "Комфорт: Привод центрального замка двери переднего пассажира (F221)",
        "00930" to "Комфорт: Привод центрального замка задней левой двери (F222)",
        "00931" to "Комфорт: Привод центрального замка задней правой двери (F223)",
        "00943" to "Нагревательный элемент наружного зеркала со стороны водителя (Z4)",
        "00944" to "Нагревательный элемент наружного зеркала со стороны пассажира (Z5)",
        "00955" to "Ключ 1: превышен предел адаптации",
        "00956" to "Ключ 2: превышен предел адаптации",
        "01039" to "Датчик температуры ОЖ для указателя на приборке (G2)",
        "01128" to "Считывающая катушка иммобилайзера (D2)",
        "01134" to "Звуковой сигнал охранной сигнализации (H12)",
        "01135" to "Датчики охраны салона",
        "01176" to "Ключ: слишком слабый сигнал (Иммобилайзер)",
        "01177" to "Блок управления двигателем не авторизован (Иммо)",
        "01203" to "Электрическое соединение ABS и комбинации приборов",
        "01217" to "Airbag: Пиропатрон боковой подушки водителя (N199)",
        "01218" to "Airbag: Пиропатрон боковой подушки пассажира (N200)",
        "01274" to "Климат: Исполнительный электродвигатель заслонки воздухозаборника (V71)",
        "01304" to "Магнитола (Radio): нет связи",
        "01312" to "Шина данных-привод: неисправность",
        "01314" to "Блок управления двигателем: нет связи",
        "01315" to "Блок управления АКПП: нет связи",
        "01316" to "Блок управления ABS: нет связи",
        "01317" to "Блок управления в комбинации приборов (J285): нет связи",
        "01320" to "Блок управления Climatronic (J255): нет связи",
        "01330" to "Центральный блок управления систем комфорта (J393): нет связи",
        "01331" to "Блок управления двери водителя (J386): нет связи",
        "01332" to "Блок управления двери переднего пассажира (J387): нет связи",
        "01336" to "Шина данных-комфорт: работа в однопроводном режиме",
        "01423" to "ESP: Датчик поперечного ускорения (G200)",
        "01435" to "ESP: Датчик давления в тормозной системе (G201)",
        "01542" to "ESP: Датчик скорости поворота (G202)",
        "16500" to "Датчик температуры ОЖ (G62): недостоверный сигнал (AEB)",
        "16514" to "Лямбда-зонд 1 (B1 S1): сбой электрической цепи (AEB)",
        "17967" to "Блок дроссельной заслонки (J338): ошибка базовой установки",
        "17972" to "Блок дроссельной заслонки (J338): недостаточное напряжение при адаптации",
        "17978" to "Блокирован блок управления двигателем (Иммобилайзер)",
        "18010" to "Напряжение питания на клемме 30: слишком низкое",
        "65535" to "Неисправен блок управления (внутренняя ошибка памяти ЭБУ)"
    )

    private val engine18TGroupsPresets = listOf(
        Triple(0, "000 — Сырые каналы ЭБУ (AEB / KWP1281)", listOf("Канал 1–3", "Канал 4–6", "Канал 7–8", "Канал 9–10")),
        Triple(1, "001 — ХХ / Температура ОЖ / Лямбда / Флаги", listOf("Обороты ХХ", "Темп. ОЖ (G62)", "Лямбда-корр.", "Флаги условий")),
        Triple(2, "002 — Обороты / Нагрузка / Впрыск / ДМРВ", listOf("Обороты", "Нагрузка ДВС", "Время впрыска", "Расход ДМРВ (G70)")),
        Triple(3, "003 — Обороты / ДМРВ / Дроссель / УОЗ", listOf("Обороты", "Расход ДМРВ", "Угол дросселя", "УОЗ")),
        Triple(4, "004 — Обороты / Напряжение / ОЖ / Впуск", listOf("Обороты", "Напряжение АКБ", "Темп. ОЖ (G62)", "Темп. впуска (G42)")),
        Triple(7, "007 — Лямбда / Коррекции / Состояние (AEB)", listOf("Параметр 1", "Параметр 2", "Параметр 3", "Параметр 4")),
        Triple(10, "010 — Нагрузка / Дроссель / Обороты / УОЗ (AEB)", listOf("Нагрузка", "Угол ДЗ", "Обороты", "УОЗ")),
        Triple(13, "013 — Детонация / Откат УОЗ по цил. (AEB)", listOf("Цил. 1 / 2", "Цил. 3 / 4", "Коррекция", "Статус")),
        Triple(15, "015 — Пропуски зажигания (Цил. 1–3, AWM)", listOf("Пропуски Цил.1", "Пропуски Цил.2", "Пропуски Цил.3", "Счётчик пропусков")),
        Triple(16, "016 — Пропуски зажигания (Цил. 4, AWM)", listOf("Пропуски Цил.4", "Окно 2", "Окно 3", "Счётчик пропусков")),
        Triple(20, "020 — Откат УОЗ по детонации (Цил. 1–4, AWM)", listOf("Ретард Цил. 1", "Ретард Цил. 2", "Ретард Цил. 3", "Ретард Цил. 4")),
        Triple(25, "025 — Управление наддувом / Клапан N75 (AEB)", listOf("Обороты", "Нагрузка", "Скважность N75", "Давление / Расчёт")),
        Triple(31, "031 — Состав смеси Лямбда Факт/Запрос (AWM)", listOf("Лямбда Факт", "Лямбда Запрос", "Окно 3", "Окно 4")),
        Triple(32, "032 — Топливные коррекции Адаптация (AWM)", listOf("Аддитив (ХХ)", "Мультипл. (Нагр.)", "Окно 3", "Окно 4")),
        Triple(60, "060 — Адаптация ДЗ электропедаль (AWM)", listOf("Потенц. ДЗ 1", "Потенц. ДЗ 2", "Счётчик шагов", "Статус Адапт.")),
        Triple(91, "091 — Фазорегулятор впуска N205 (AWM)", listOf("Обороты", "Нагрузка", "Регулирование", "Сдвиг распредв.")),
        Triple(93, "093 — Фазы ГРМ / Растяжение цепи (AWM)", listOf("Обороты", "Нагрузка", "Фаза Банк 1", "Окно 4")),
        Triple(98, "098 — Адаптация ДЗ тросик (AEB)", listOf("Потенц. 1 (В)", "Потенц. 2 (В)", "Позиция / Режим", "Статус ADP")),
        Triple(115, "115 — Давление наддува Запрос / Факт (AWM)", listOf("Обороты", "Нагрузка ДВС", "Запрос наддува", "Факт наддува")),
        Triple(118, "118 — Темп. впуска / Клапан N75 (AWM)", listOf("Обороты", "Темп. впуска", "Скважность N75", "Факт наддува"))
    )

    private val engine18TGroupsNorms = mapOf(
        0 to listOf(
            "Сырые значения каналов 1–3 (только AEB / KWP1281)",
            "Сырые значения каналов 4–6",
            "Сырые значения каналов 7–8",
            "Сырые значения каналов 9–10"
        ),
        1 to listOf(
            "Норма ХХ (прогретый): 760–880 RPM",
            "Норма рабочей температуры ОЖ (G62): 80–105 °C",
            "Норма лямбда-регулирования: от -10% до +10%",
            "Битовые флаги готовности условий ХХ (11111111)"
        ),
        2 to listOf(
            "Норма ХХ: 760–880 RPM; отсечка: ~6500 RPM",
            "Расчётная нагрузка ДВС: 15–25% на ХХ (в мс на AEB / % на AWM)",
            "Время открытия форсунок на ХХ: 2.0–4.5 мс",
            "Расход воздуха ДМРВ (G70): 2.2–4.2 г/с на ХХ, ~120–145 г/с в пике"
        ),
        3 to listOf(
            "Обороты коленвала: норма ХХ 760–880 RPM",
            "Расход воздуха ДМРВ (G70): 2.2–4.2 г/с на ХХ",
            "Угол открытия дроссельной заслонки: 1.5–5.0% на ХХ",
            "Угол опережения зажигания (УОЗ): 6–15° BTDC на ХХ"
        ),
        4 to listOf(
            "Обороты двигателя (RPM)",
            "Напряжение бортсети (клемма 30): норма 13.5–14.4 V при работе ДВС",
            "Температура охлаждающей жидкости (G62): 80–105 °C",
            "Температура воздуха на впуске (G42): на 5–25 °C выше улицы"
        ),
        7 to listOf(
            "Лямбда-коррекция / адаптация (AEB)",
            "Состояние лямбда-регулирования (AEB)",
            "Параметр смеси 3",
            "Флаг состояния"
        ),
        10 to listOf(
            "Расчётная нагрузка двигателя (AEB)",
            "Угол открытия дроссельной заслонки (%)",
            "Обороты двигателя (RPM)",
            "Угол опережения зажигания (°)"
        ),
        13 to listOf(
            "Откат УОЗ по детонации Цил. 1 / Цил. 2 (AEB)",
            "Откат УОЗ по детонации Цил. 3 / Цил. 4 (AEB)",
            "Коррекция детонации",
            "Статус регулирования"
        ),
        15 to listOf(
            "Счётчик пропусков зажигания Цил. 1: норма 0 (AWM)",
            "Счётчик пропусков зажигания Цил. 2: норма 0",
            "Счётчик пропусков зажигания Цил. 3: норма 0",
            "Общий счётчик пропусков (при >5–10 мигает Check Engine)"
        ),
        16 to listOf(
            "Счётчик пропусков зажигания Цил. 4: норма 0 (AWM)",
            "Резервное окно 2",
            "Резервное окно 3",
            "Общий счётчик пропусков воспламенения"
        ),
        20 to listOf(
            "Откат УОЗ по детонации Цил. 1: норма 0° (допустимо до 3–4°)",
            "Откат УОЗ по детонации Цил. 2: норма 0° (допустимо до 3–4°)",
            "Откат УОЗ по детонации Цил. 3: норма 0° (допустимо до 3–4°)",
            "Откат УОЗ по детонации Цил. 4: норма 0° (допустимо до 3–4°)"
        ),
        25 to listOf(
            "Обороты коленвала (RPM, AEB)",
            "Расчётная нагрузка двигателя",
            "Скважность клапана N75 (%): 0% на ХХ, 60–90% под нагрузкой",
            "Контроль наддува / расчётное давление"
        ),
        31 to listOf(
            "Текущий состав смеси (широкополосный зонд B1 S1): ~1.000 на ХХ (AWM)",
            "Заданный ЭБУ состав смеси: 1.000 (круиз) / 0.80–0.85 (полный газ)",
            "Резервное окно 3",
            "Резервное окно 4"
        ),
        32 to listOf(
            "Аддитив (смесь на ХХ): норма от -5% до +5% (>+8% = подсос воздуха)",
            "Мультипликатив (под нагрузкой): норма от -8% до +8% (>+10% = нехватка топлива/ДМРВ)",
            "Резервное окно 3",
            "Резервное окно 4"
        ),
        60 to listOf(
            "Датчик угла ДЗ 1 (G187): плавное изменение от ~12% до ~86% (AWM)",
            "Датчик угла ДЗ 2 (G188): встречный сигнал от ~88% до ~14%",
            "Счётчик шагов адаптации (0..8)",
            "Статус базовой установки: должно стать ADP OK"
        ),
        91 to listOf(
            "Обороты двигателя (RPM, AWM)",
            "Нагрузка двигателя (%)",
            "Регулирование фаз: 0 = выкл (ХХ), 1 = активно (нагрузка)",
            "Текущий сдвиг распредвала: 0° KW на ХХ, до +22° KW под нагрузкой"
        ),
        93 to listOf(
            "Обороты двигателя (RPM, AWM)",
            "Нагрузка двигателя (%)",
            "Синхронизация валов (растяжение цепи ГРМ): норма от -6° до +6° KW",
            "Резервное окно 4"
        ),
        98 to listOf(
            "Напряжение 1-го потенциометра ДЗ (AEB, ~0.5–4.5 В)",
            "Напряжение 2-го потенциометра ДЗ (AEB, ~4.5–0.5 В)",
            "Положение заслонки / признак ХХ",
            "Статус адаптации: ADP RUN -> ADP OK"
        ),
        115 to listOf(
            "Обороты двигателя: пик наддува достигается к 2500–3500 RPM (AWM)",
            "Расчётная нагрузка двигателя (%)",
            "Запрос наддува ЭБУ: ~1000 мбар (ХХ) / 1600–1750 мбар (сток пик)",
            "Факт наддува во впуске (G31): должен совпадать с запросом ±50 мбар"
        ),
        118 to listOf(
            "Обороты двигателя (RPM, AWM)",
            "Температура воздуха после интеркулера: норма до 45–55 °C в жару",
            "Тактирование клапана N75: 0% на ХХ, 60–85% при разгоне",
            "Фактическое абсолютное давление наддува (мбар)"
        )
    )

    private val tcu5hp19Presets = listOf(
        Triple(1, "001 — Валы АКПП / Текущая передача", listOf("Обороты ДВС", "Входной вал (турб.)", "Выходной вал", "Текущая передача")),
        Triple(2, "002 — Селектор F125 / Напряжение / Скорость", listOf("Положение селектора", "Переключатель F125", "Напряжение АКПП", "Скорость авто")),
        Triple(3, "003 — Педаль газа / Крутящий момент", listOf("Угол педали газа", "Нагрузка / Момент", "Выключатель тормоза", "Режим Tiptronic")),
        Triple(4, "004 — Температура масла ATF / Блокировка ГДТ", listOf("Температура ATF", "Состояние ГДТ", "Проскальзывание ГДТ", "Ток клапана N218")),
        Triple(5, "005 — Гидротрансформатор (Детально)", listOf("Обороты ДВС", "Обороты турбины", "Проскальзывание ГДТ", "Температура ATF")),
        Triple(6, "006 — Главный регулятор давления (EDS 1)", listOf("Ток регулятора N215", "Заданное давление", "Передача", "Температура ATF")),
        Triple(7, "007 — Адаптивная программа (DSP) / Кик-даун", listOf("Фактор стиля езды", "Режим программы", "Выключатель KickDown", "Уклон / Нагрузка")),
        Triple(8, "008 — Соленоиды переключения (MV1 / MV2 / MV3)", listOf("Соленоид 1 (N88)", "Соленоид 2 (N89)", "Соленоид 3 (N90)", "Блокировка селектора")),
        Triple(9, "009 — Регуляторы муфт (EDS 2 / EDS 3 / EDS 4)", listOf("Ток EDS 2 (N216)", "Ток EDS 3 (N217)", "Ток EDS 4 (N218)", "Напряжение клапанов"))
    )

    private val tcu5hp19Norms = mapOf(
        1 to listOf(
            "Обороты коленвала двигателя (норма ХХ: 760–860 RPM)",
            "Обороты турбинного колеса ГДТ: на P/N ≈ оборотам ДВС, на D при тормозе = 0 RPM",
            "Обороты выходного вала АКПП: 0 RPM на месте, пропорциональны скорости в движении",
            "Фактически включённая передача: P/N, R, 1, 2, 3, 4 или 5"
        ),
        2 to listOf(
            "Положение рычага селектора: P, R, N, D, 4, 3, 2",
            "4-битный код датчика F125 (проверка исправности контактов селектора)",
            "Напряжение питания ЭБУ АКПП (клемма 15): норма 13.5–14.4 V при заведённом ДВС",
            "Скорость автомобиля по датчику АКПП (G38), км/ч"
        ),
        3 to listOf(
            "Положение педали акселератора от ЭБУ двигателя: 0% (отпущена) .. 100% (полный газ)",
            "Расчётный крутящий момент двигателя, передаваемый по шине CAN (Нм)",
            "Сигнал лягушки тормоза (F): 0 = отпущен, 1 = нажат (разблокировка селектора P/N)",
            "Кнопки ручного режима Tiptronic (+ / − на кулисе или руле)"
        ),
        4 to listOf(
            "Уровень ATF проверять строго при 35–45 °C! Рабочая темп.: 70–105 °C (перегрев >125 °C)",
            "Режим муфты блокировки ГДТ: Open (разомкнута), Regul. (пробуксовка), Closed (замкнута)",
            "Проскальзывание ГДТ: при статусе Closed должно быть 0–30 RPM (если >60 — износ фрикциона ГДТ)",
            "Ток клапана управления блокировкой ГДТ (N218): ~0.05 А (Open) .. ~0.85 А (Closed)"
        ),
        5 to listOf(
            "Обороты коленвала двигателя (RPM)",
            "Обороты входного вала коробки передач (после гидротрансформатора)",
            "Разница (ДВС − Турбина): при заблокированном ГДТ на трассе норма 0–25 RPM",
            "Температура трансмиссионного масла ATF (°C)"
        ),
        6 to listOf(
            "Ток главного регулятора линейного давления (N215): ~0.85 А на ХХ (мин. давление) .. 0.05 А (макс. давление)",
            "Расчётное давление в главной магистрали АКПП",
            "Текущая передача",
            "Температура масла ATF (°C)"
        ),
        7 to listOf(
            "Коэффициент адаптации стиля вождения DSP (от спокойного до спортивного)",
            "Активная карта переключений (Эконом / Спорт / Прогрев катализатора / Горный режим)",
            "Состояние кнопки Kick-Down под педалью газа",
            "Расчётное сопротивление движению (подъём / загрузка автомобиля)"
        ),
        8 to listOf(
            "Состояние электромагнитного клапана 1 (0 = выкл, 1 = вкл)",
            "Состояние электромагнитного клапана 2 (0 = выкл, 1 = вкл)",
            "Состояние электромагнитного клапана 3 (0 = выкл, 1 = вкл)",
            "Состояние электромагнита блокировки рычага селектора Shift-Lock (N110)"
        ),
        9 to listOf(
            "Ток регулятора давления тормоза/муфты EDS 2 (N216), Ампер",
            "Ток регулятора давления тормоза/муфты EDS 3 (N217), Ампер",
            "Ток регулятора блокировки ГДТ EDS 4 (N218), Ампер",
            "Опорное напряжение питания соленоидов в гидроблоке (V)"
        )
    )

    private val awmOutputSteps = listOf(
        "Шаг 1: Реле топливного насоса (J17)",
        "Шаг 2: Форсунка цилиндра 1 (N30)",
        "Шаг 3: Форсунка цилиндра 2 (N31)",
        "Шаг 4: Форсунка цилиндра 3 (N32)",
        "Шаг 5: Форсунка цилиндра 4 (N33)",
        "Шаг 6: Клапан вентиляции бака EVAP (N80)",
        "Шаг 7: Электромагнитный клапан наддува (N75)",
        "Шаг 8: Клапан регулятора фаз ГРМ (N205)",
        "Шаг 9: Реле насоса вторичного воздуха (J299)",
        "Шаг 10: Вентилятор охлаждения радиатора"
    )
    private var outputTestStepIndex = 0

    private val modules = listOf(
        Pair("01 - Двигатель (1.8T AEB / AWM)", 0x01),
        Pair("02 - АКПП (KWP1281)", 0x02),
        Pair("03 - ABS Тормоза (KWP1281)", 0x03),
        Pair("15 - Подушки Airbags (KWP1281)", 0x15),
        Pair("17 - Приборная панель (KWP1281)", 0x17),
        Pair("46 - Блок комфорта (KWP1281)", 0x46)
    )

    private fun currentEnginePresets(): List<Triple<Int, String, List<String>>> {
        val isTcu = (spinnerModule.selectedItemPosition == 1)
        return if (isTcu) tcu5hp19Presets else engine18TGroupsPresets
    }

    private fun currentEngineNorms(): Map<Int, List<String>> {
        val isTcu = (spinnerModule.selectedItemPosition == 1)
        return if (isTcu) tcu5hp19Norms else engine18TGroupsNorms
    }

    private fun detectAndApplyEngineProfile(protocol: String, idText: String): String {
        val upperId = idText.uppercase(Locale.US)
        val detected = when {
            upperId.contains("AEB") -> "AEB"
            upperId.contains("AWM") -> "AWM"
            protocol == "KWP2000" -> "AWM"
            protocol == "KWP1281" -> "AEB"
            else -> selectedEngineProfile
        }
        selectedEngineProfile = detected
        return detected
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (ACTION_USB_PERMISSION == intent.action) {
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                if (granted) connectUsbAndEcu() else log("Доступ к USB отклонён.")
            }
        }
    }

private val prefs by lazy {
        getSharedPreferences("vag_kkl_prefs", Context.MODE_PRIVATE)
    }

    private fun saveConnectionPrefs(adapterMode: Int, btAddress: String? = null) {
        prefs.edit().apply {
            putInt("adapter_mode", adapterMode)
            if (btAddress != null) {
                putString("bt_device_address", btAddress)
            }
            apply()
        }
    }

    private fun getSavedAdapterMode(): Int = prefs.getInt("adapter_mode", 0)

    private fun getSavedBtAddress(): String? = prefs.getString("bt_device_address", null)

    @SuppressLint("MissingPermission")
    private fun getSavedBtDeviceLabel(adapter: BluetoothAdapter?): String {
        val savedAddr = getSavedBtAddress() ?: return "не выбрано"
        val bondedName = adapter?.bondedDevices?.firstOrNull {
            it.address.equals(savedAddr, ignoreCase = true)
        }?.name
        return if (!bondedName.isNullOrBlank()) "$bondedName ($savedAddr)" else savedAddr
    }

    private fun refreshBtDeviceHint() {
        if (!::tvSavedBtDevice.isInitialized) return
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter
        val savedAddr = getSavedBtAddress()
        if (savedAddr.isNullOrBlank()) {
            tvSavedBtDevice.text = "BT ELM327: устройство не выбрано"
            tvSavedBtDevice.setTextColor(Color.parseColor("#8B949E"))
        } else {
            val label = getSavedBtDeviceLabel(adapter)
            tvSavedBtDevice.text = "BT ELM327: $label"
            tvSavedBtDevice.setTextColor(Color.parseColor("#79C0FF"))
        }
    }

    private fun saveLogGroupsPrefs() {
        val raw = selectedLogGroups.joinToString(",")
        prefs.edit().putString("logger_groups", raw).apply()
    }

    private fun loadLogGroupsPrefs() {
        selectedLogGroups.clear()
        if (!prefs.contains("logger_groups")) {
            selectedLogGroups.addAll(listOf(1, 115, 20))
            return
        }
        val raw = prefs.getString("logger_groups", "").orEmpty().trim()
        if (raw.isEmpty()) return
        raw.split(",").forEach { part ->
            val n = part.trim().toIntOrNull()
            if (n != null && n in 0..255 && !selectedLogGroups.contains(n)) {
                selectedLogGroups.add(n)
            }
        }
    }

    // Возвращает (текст_статуса_или_null, hex_цвета)
    private fun evaluateParameterNorm(
        gNum: Int,
        windowIdx: Int,
        decodedText: String,
        formulaCode: Int,
        a: Int,
        b: Int
    ): Pair<String?, String> {
        val numMatch = Regex("""[-+]?\d+(?:\.\d+)?""").find(decodedText)
        val numVal = numMatch?.value?.toDoubleOrNull()
        val isTcu = (spinnerModule.selectedItemPosition == 1)

        if (isTcu) {
            if (gNum == 2 && windowIdx == 2 && numVal != null) {
                return when {
                    numVal < 11.5 -> Pair("НИЗКОЕ", "#FF7B72")
                    numVal > 14.8 -> Pair("ВЫСОКОЕ", "#E3B341")
                    else -> Pair("НОРМА", "#3FB950")
                }
            }
            if (gNum == 4 && windowIdx == 0 && numVal != null) {
                return when {
                    numVal > 125.0 -> Pair("ПЕРЕГРЕВ", "#FF7B72")
                    numVal > 108.0 -> Pair("ВЫСОКАЯ", "#E3B341")
                    else -> Pair("НОРМА", "#3FB950")
                }
            }
            return Pair(null, "#58A6FF")
        }

        // Профиль ДВС 1.8T (AEB / AWM)
        when (gNum) {
            1 -> {
                if (windowIdx == 0 && numVal != null && numVal > 100.0) {
                    return if (numVal in 740.0..920.0) Pair("НОРМА", "#3FB950") else Pair("ОТКЛОНЕНИЕ", "#E3B341")
                }
                if (windowIdx == 1 && numVal != null) {
                    return when {
                        numVal > 110.0 -> Pair("ПЕРЕГРЕВ", "#FF7B72")
                        numVal < 75.0 -> Pair("НЕДОГРЕВ", "#E3B341")
                        else -> Pair("НОРМА", "#3FB950")
                    }
                }
                if (windowIdx == 2 && numVal != null) {
                    return if (Math.abs(numVal) <= 10.0) Pair("НОРМА", "#3FB950") else Pair("КОРРЕКЦИЯ", "#E3B341")
                }
            }
            2 -> {
                if (windowIdx == 3 && numVal != null) {
                    return if (numVal >= 1.8) Pair("НОРМА", "#3FB950") else Pair("ЗАНИЖЕН", "#E3B341")
                }
            }
            3 -> {
                if (windowIdx == 1 && numVal != null) {
                    return if (numVal >= 1.8) Pair("НОРМА", "#3FB950") else Pair("ЗАНИЖЕН", "#E3B341")
                }
            }
            4 -> {
                if (windowIdx == 1 && numVal != null) {
                    return when {
                        numVal < 11.8 -> Pair("НИЗКОЕ", "#FF7B72")
                        numVal < 13.3 -> Pair("ЗАНИЖЕНО", "#E3B341")
                        numVal > 14.7 -> Pair("ВЫСОКОЕ", "#E3B341")
                        else -> Pair("НОРМА", "#3FB950")
                    }
                }
                if (windowIdx == 2 && numVal != null) {
                    return when {
                        numVal > 110.0 -> Pair("ПЕРЕГРЕВ", "#FF7B72")
                        numVal < 75.0 -> Pair("НЕДОГРЕВ", "#E3B341")
                        else -> Pair("НОРМА", "#3FB950")
                    }
                }
            }
            15, 16 -> {
                if (windowIdx in 0..2 && numVal != null) {
                    return if (numVal <= 0.0) Pair("НОРМА", "#3FB950") else Pair("ПРОПУСКИ", "#FF7B72")
                }
            }
            20 -> {
                if (windowIdx in 0..3 && numVal != null) {
                    val absRetard = Math.abs(numVal)
                    return when {
                        absRetard > 6.0 -> Pair("ДЕТОНАЦИЯ", "#FF7B72")
                        absRetard > 3.5 -> Pair("ОТКАТ", "#E3B341")
                        else -> Pair("НОРМА", "#3FB950")
                    }
                }
            }
            32 -> {
                if (windowIdx in 0..1 && numVal != null) {
                    val absCorr = Math.abs(numVal)
                    return when {
                        absCorr > 12.0 -> Pair("ВНЕ НОРМЫ", "#FF7B72")
                        absCorr > 8.0 -> Pair("ПРЕДЕЛ", "#E3B341")
                        else -> Pair("НОРМА", "#3FB950")
                    }
                }
            }
            93 -> {
                if (windowIdx == 2 && numVal != null) {
                    val absPhase = Math.abs(numVal)
                    return when {
                        absPhase > 8.0 -> Pair("ЦЕПЬ/МЕТКИ", "#FF7B72")
                        absPhase > 6.0 -> Pair("ПРЕДЕЛ", "#E3B341")
                        else -> Pair("НОРМА", "#3FB950")
                    }
                }
            }
            115 -> {
                if (windowIdx == 3 && numVal != null) {
                    val bar = (numVal - 1000.0) / 1000.0
                    return when {
                        bar > 0.90 -> Pair("ПЕРЕДУВ", "#FF7B72")
                        bar < -0.55 -> Pair("НИЗКОЕ", "#E3B341")
                        else -> Pair("НОРМА", "#3FB950")
                    }
                }
            }
            118 -> {
                if (windowIdx == 1 && numVal != null) {
                    return when {
                        numVal > 70.0 -> Pair("ГОРЯЧО", "#FF7B72")
                        numVal > 55.0 -> Pair("ТЁПЛЫЙ", "#E3B341")
                        else -> Pair("НОРМА", "#3FB950")
                    }
                }
            }
        }

        if (formulaCode == 0x06 || formulaCode == 0x15) {
            if (numVal != null) {
                return if (numVal in 13.3..14.7) Pair("НОРМА", "#3FB950") else Pair("НАПРЯЖ.", "#E3B341")
            }
        }
        return Pair(null, "#58A6FF")
    }

    private fun makeCardBg(fillHex: String, strokeHex: String = "#2A363F", radiusDp: Float = 14f): GradientDrawable {
        val d = resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * d
            setColor(Color.parseColor(fillHex))
            setStroke((1.2f * d).toInt(), Color.parseColor(strokeHex))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1117"))
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        val topCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardBg("#161B22", "#30363D", 16f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        viewDotStatus = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF5252"))
            }
        }
        statusRow.addView(viewDotStatus, LinearLayout.LayoutParams(dp(10), dp(10)).apply { rightMargin = dp(8) })

        tvStatus = TextView(this).apply {
            text = "USB: Не подключен"
            textSize = 13f
            setTextColor(Color.parseColor("#FF7B72"))
            setTypeface(null, Typeface.BOLD)
        }
        statusRow.addView(tvStatus, LinearLayout.LayoutParams(0, -2, 1f))
        topCard.addView(statusRow)

        tvEcuInfo = TextView(this).apply {
            text = "ЭБУ: ожидание подключения"
            textSize = 12f
            setTextColor(Color.parseColor("#8B949E"))
            setPadding(0, dp(4), 0, dp(8))
        }
        topCard.addView(tvEcuInfo)
        tvEcuInfo.setOnClickListener { showEcuFullInfoDialog() }

        loadLogGroupsPrefs()
        val savedMode = getSavedAdapterMode().coerceIn(0, 1)
        isBluetoothMode = (savedMode == 1)

        spinnerAdapterType = Spinner(this).apply {
            background = makeCardBg("#21262D", "#388BFD", 10f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Адаптер: USB KKL (Все блоки)", "Адаптер: BT ELM327 v1.5 (1.8T Двигатель)")
            )
            setSelection(savedMode, false)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                    isBluetoothMode = (pos == 1)
                    saveConnectionPrefs(pos)
                    if (isBluetoothMode) spinnerModule.setSelection(0)
                    tvSavedBtDevice.visibility = if (isBluetoothMode) View.VISIBLE else View.GONE
                    if (isBluetoothMode) refreshBtDeviceHint()
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        topCard.addView(spinnerAdapterType, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })

        tvSavedBtDevice = TextView(this).apply {
            textSize = 11f
            setPadding(dp(4), 0, dp(4), dp(6))
            visibility = if (isBluetoothMode) View.VISIBLE else View.GONE
            setOnClickListener { requestBluetoothElmConnection(forcePicker = true) }
        }
        refreshBtDeviceHint()
        topCard.addView(tvSavedBtDevice, LinearLayout.LayoutParams(-1, -2))

        spinnerModule = Spinner(this).apply {
            background = makeCardBg("#21262D", "#38424D", 10f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, modules.map { it.first })
        }
        topCard.addView(spinnerModule, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val connBtnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnConnect = Button(this).apply {
            text = "ПОДКЛЮЧИТЬ"
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#1F6FEB", "#388BFD", 10f)
        }
        val btnDisconnect = Button(this).apply {
            text = "СТОП"
            textSize = 13f
            setTextColor(Color.parseColor("#FF7B72"))
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#21262D", "#484F58", 10f)
        }
        connBtnRow.addView(btnConnect, LinearLayout.LayoutParams(0, dp(42), 2.2f).apply { rightMargin = dp(8) })
        connBtnRow.addView(btnDisconnect, LinearLayout.LayoutParams(0, dp(42), 1f))
        topCard.addView(connBtnRow)

        root.addView(topCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val mainMenuRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val btnOpenDtc = Button(this).apply {
            text = "ОШИБКИ (DTC)"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#161B22", "#DA3633", 14f)
            setOnClickListener { screenDtcOverlay.visibility = View.VISIBLE }
        }
        val btnOpenLive = Button(this).apply {
            text = "ПАРАМЕТРЫ"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#161B22", "#1F6FEB", 14f)
            setOnClickListener { screenLiveOverlay.visibility = View.VISIBLE }
        }
        mainMenuRow.addView(btnOpenDtc, LinearLayout.LayoutParams(0, dp(56), 1f).apply { rightMargin = dp(8) })
        mainMenuRow.addView(btnOpenLive, LinearLayout.LayoutParams(0, dp(56), 1f))
        root.addView(mainMenuRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val logHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tvLogLbl = TextView(this).apply {
            text = "ЖУРНАЛ ОБМЕНА (ЛОГ)"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#8B949E"))
        }
        val btnClearLog = TextView(this).apply {
            text = "ОЧИСТИТЬ"
            textSize = 11f
            setTextColor(Color.parseColor("#79C0FF"))
            setPadding(dp(8), dp(4), dp(4), dp(4))
        }
        logHeaderRow.addView(tvLogLbl, LinearLayout.LayoutParams(0, -2, 1f))
        logHeaderRow.addView(btnClearLog)
        root.addView(logHeaderRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })

        tvOutput = TextView(this).apply {
            text = "Готов к работе (USB KKL / BT ELM327)...\n"
            textSize = 11f
            setTextColor(Color.parseColor("#3FB950"))
            background = makeCardBg("#090C10", "#21262D", 12f)
            typeface = Typeface.MONOSPACE
            setPadding(dp(12), dp(12), dp(12), dp(12))
            movementMethod = ScrollingMovementMethod()
        }
        root.addView(tvOutput, LinearLayout.LayoutParams(-1, 0, 1f))

        val frameRoot = FrameLayout(this)
        frameRoot.addView(root, FrameLayout.LayoutParams(-1, -1))

        screenDtcOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1117"))
            setPadding(dp(14), dp(14), dp(14), dp(14))
            visibility = View.GONE
            isClickable = true
        }
        val dtcTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val btnBackFromDtc = Button(this).apply {
            text = "← НАЗАД"
            textSize = 12f
            setTextColor(Color.WHITE)
            background = makeCardBg("#21262D", "#484F58", 10f)
            setOnClickListener { screenDtcOverlay.visibility = View.GONE }
        }
        val tvDtcScreenTitle = TextView(this).apply {
            text = "НЕИСПРАВНОСТИ (DTC)"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        dtcTopBar.addView(btnBackFromDtc, LinearLayout.LayoutParams(dp(96), dp(38)))
        dtcTopBar.addView(tvDtcScreenTitle, LinearLayout.LayoutParams(0, -2, 1f))
        screenDtcOverlay.addView(dtcTopBar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val dtcActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnReadDtc = Button(this).apply {
            text = "СЧИТАТЬ"
            textSize = 12f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#238636", "#2EA043", 10f)
        }
        val btnClearDtc = Button(this).apply {
            text = "СТЕРЕТЬ"
            textSize = 12f
            setTextColor(Color.parseColor("#FF7B72"))
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#21262D", "#DA3633", 10f)
        }
        val btnCopyDtc = Button(this).apply {
            text = "КОПИР."
            textSize = 12f
            setTextColor(Color.parseColor("#C9D1D9"))
            background = makeCardBg("#21262D", "#38424D", 10f)
        }
        dtcActions.addView(btnReadDtc, LinearLayout.LayoutParams(0, dp(42), 1.2f).apply { rightMargin = dp(6) })
        dtcActions.addView(btnClearDtc, LinearLayout.LayoutParams(0, dp(42), 1.1f).apply { rightMargin = dp(6) })
        dtcActions.addView(btnCopyDtc, LinearLayout.LayoutParams(0, dp(42), 0.9f))
        screenDtcOverlay.addView(dtcActions, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        tvDtcSummary = TextView(this).apply {
            text = "Нажмите «Считать» для проверки неисправностей"
            textSize = 12f
            setTextColor(Color.parseColor("#8B949E"))
            setPadding(dp(4), 0, dp(4), dp(6))
        }
        screenDtcOverlay.addView(tvDtcSummary)

        val dtcScroll = ScrollView(this)
        dtcListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        dtcScroll.addView(dtcListContainer)
        screenDtcOverlay.addView(dtcScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        frameRoot.addView(screenDtcOverlay, FrameLayout.LayoutParams(-1, -1))

        screenLiveOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1117"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            visibility = View.GONE
            isClickable = true
        }
        val liveTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val btnBackFromLive = Button(this).apply {
            text = "← НАЗАД"
            textSize = 12f
            setTextColor(Color.WHITE)
            background = makeCardBg("#21262D", "#484F58", 10f)
            setOnClickListener {
                pollingJob?.cancel()
                btnPollToggle.text = "СТАРТ ОПРОСА"
                screenLiveOverlay.visibility = View.GONE
            }
        }
        val tvLiveScreenTitle = TextView(this).apply {
            text = "ПАРАМЕТРЫ И СЕРВИС"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        liveTopBar.addView(btnBackFromLive, LinearLayout.LayoutParams(dp(92), dp(36)))
        liveTopBar.addView(tvLiveScreenTitle, LinearLayout.LayoutParams(0, -2, 1f))
        screenLiveOverlay.addView(liveTopBar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val grpControlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val btnMinus = Button(this).apply {
            text = "−"
            textSize = 18f
            setTextColor(Color.WHITE)
            background = makeCardBg("#21262D", "#38424D", 10f)
        }
        etGroup = EditText(this).apply {
            setText("001")
            inputType = InputType.TYPE_CLASS_NUMBER
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = makeCardBg("#161B22", "#388BFD", 10f)
            gravity = Gravity.CENTER
        }
        val btnPlus = Button(this).apply {
            text = "+"
            textSize = 18f
            setTextColor(Color.WHITE)
            background = makeCardBg("#21262D", "#38424D", 10f)
        }
        btnPollToggle = Button(this).apply {
            text = "СТАРТ ОПРОСА"
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#1F6FEB", "#388BFD", 10f)
        }
        grpControlRow.addView(btnMinus, LinearLayout.LayoutParams(dp(44), dp(42)).apply { rightMargin = dp(6) })
        grpControlRow.addView(etGroup, LinearLayout.LayoutParams(dp(72), dp(42)).apply { rightMargin = dp(6) })
        grpControlRow.addView(btnPlus, LinearLayout.LayoutParams(dp(44), dp(42)).apply { rightMargin = dp(8) })
        grpControlRow.addView(btnPollToggle, LinearLayout.LayoutParams(0, dp(42), 1f))
        screenLiveOverlay.addView(grpControlRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val presets = listOf(
            Pair("001 ХХ/ОЖ", 1),
            Pair("003 ДМРВ", 3),
            Pair("020 Детон", 20),
            Pair("032 Смесь", 32),
            Pair("115 Наддув", 115)
        )
        for ((title, num) in presets) {
            val chip = TextView(this).apply {
                text = title
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#79C0FF"))
                background = makeCardBg("#161B22", "#30363D", 8f)
                setPadding(dp(3), dp(7), dp(3), dp(7))
                setOnClickListener {
                    etGroup.setText(num.toString().padStart(3, '0'))
                    if (pollingJob?.isActive == true) {
                        pollingJob?.cancel()
                        toggleGroupPolling()
                    }
                }
            }
            presetRow.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) })
        }
        screenLiveOverlay.addView(presetRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val liveContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val valList = mutableListOf<TextView>()
        val lblList = mutableListOf<TextView>()
        val normList = mutableListOf<TextView>()

        for (idx in 0 until 4) {
            val cellCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = makeCardBg("#161B22", "#263238", 14f)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            val topLine = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val lbl = TextView(this).apply {
                text = "ОКНО ${idx + 1}"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#E6EDF3"))
            }
            val vTxt = TextView(this).apply {
                text = "---"
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#58A6FF"))
                gravity = Gravity.END
            }
            topLine.addView(lbl, LinearLayout.LayoutParams(0, -2, 1.3f))
            topLine.addView(vTxt, LinearLayout.LayoutParams(0, -2, 1f))
            cellCard.addView(topLine)

            val normTxt = TextView(this).apply {
                text = "Выберите группу или запустите опрос для просмотра нормы"
                textSize = 12f
                setTextColor(Color.parseColor("#8B949E"))
                setPadding(0, dp(6), 0, 0)
            }
            cellCard.addView(normTxt)

            lblList.add(lbl)
            valList.add(vTxt)
            normList.add(normTxt)
            liveContent.addView(cellCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        tvCellValues = valList
        tvCellLabels = lblList
        tvCellNorms = normList

        val btnFullBoost = Button(this).apply {
            text = "НАДДУВ ВО ВЕСЬ ЭКРАН (ГРУППА 115)"
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#1F6FEB", "#58A6FF", 12f)
            setOnClickListener { openFullScreenBoost() }
        }
        liveContent.addView(btnFullBoost, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(4) })

        val btnTba060 = Button(this).apply {
            text = "АДАПТАЦИЯ ДРОССЕЛЬНОЙ ЗАСЛОНКИ (060 / 098)"
            textSize = 13f
            setTextColor(Color.parseColor("#79C0FF"))
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#161B22", "#388BFD", 12f)
            setOnClickListener { confirmThrottleAdaptation() }
        }
        liveContent.addView(btnTba060, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })

        val extraToolsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnGroupCatalog = Button(this).apply {
            text = "ГРУППЫ 1.8T"
            textSize = 13f
            setTextColor(Color.parseColor("#E6EDF3"))
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#21262D", "#484F58", 12f)
            setOnClickListener { showAwmGroupsDialog() }
        }
        val btnOutputTests = Button(this).apply {
            text = "ТЕСТ ИСПОЛНИТЕЛЕЙ"
            textSize = 13f
            setTextColor(Color.parseColor("#E3B341"))
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#161B22", "#D29922", 12f)
            setOnClickListener { openOutputTestDialog() }
        }
        extraToolsRow.addView(btnGroupCatalog, LinearLayout.LayoutParams(0, dp(46), 1f).apply { rightMargin = dp(8) })
        extraToolsRow.addView(btnOutputTests, LinearLayout.LayoutParams(0, dp(46), 1.3f))
        liveContent.addView(extraToolsRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(8) })

        val btnOpenMultiLogger = Button(this).apply {
            text = "МУЛЬТИ-ЛОГГЕР ГРУПП (CSV)"
            textSize = 13f
            setTextColor(Color.parseColor("#3FB950"))
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#161B22", "#2EA043", 12f)
            setOnClickListener {
                refreshLoggerQueueUi()
                screenLoggerOverlay.visibility = View.VISIBLE
            }
        }
        liveContent.addView(btnOpenMultiLogger, LinearLayout.LayoutParams(-1, dp(46)).apply { bottomMargin = dp(18) })

        val liveScroll = ScrollView(this).apply { addView(liveContent) }
        screenLiveOverlay.addView(liveScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        frameRoot.addView(screenLiveOverlay, FrameLayout.LayoutParams(-1, -1))

        // --- ПОЛНОЭКРАННОЕ ОКНО: МУЛЬТИ-ЛОГГЕР ГРУПП (CSV) ---
        screenLoggerOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1117"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            visibility = View.GONE
            isClickable = true
        }
        val logTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val btnBackFromLogger = Button(this).apply {
            text = "← НАЗАД"
            textSize = 12f
            setTextColor(Color.WHITE)
            background = makeCardBg("#21262D", "#484F58", 10f)
            setOnClickListener {
                if (isMultiLogging) stopAndSaveMultiLog()
                screenLoggerOverlay.visibility = View.GONE
            }
        }
        val tvLoggerTitle = TextView(this).apply {
            text = "ЛОГГЕР ГРУПП (CSV -> ДОКУМЕНТЫ)"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        logTopBar.addView(btnBackFromLogger, LinearLayout.LayoutParams(dp(92), dp(36)))
        logTopBar.addView(tvLoggerTitle, LinearLayout.LayoutParams(0, -2, 1f))
        screenLoggerOverlay.addView(logTopBar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val loggerAddRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnAddLogGroup = Button(this).apply {
            text = "+ ДОБАВИТЬ ГРУППУ"
            textSize = 12f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#1F6FEB", "#388BFD", 10f)
            setOnClickListener { showAddLogGroupDialog() }
        }
        val btnClearLogQueue = Button(this).apply {
            text = "ОЧИСТИТЬ СПИСОК"
            textSize = 12f
            setTextColor(Color.parseColor("#FF7B72"))
            background = makeCardBg("#21262D", "#DA3633", 10f)
            setOnClickListener {
                if (!isMultiLogging) {
                    selectedLogGroups.clear()
                    saveLogGroupsPrefs()
                    refreshLoggerQueueUi()
                }
            }
        }
        loggerAddRow.addView(btnAddLogGroup, LinearLayout.LayoutParams(0, dp(42), 1.3f).apply { rightMargin = dp(6) })
        loggerAddRow.addView(btnClearLogQueue, LinearLayout.LayoutParams(0, dp(42), 1f))
        screenLoggerOverlay.addView(loggerAddRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

        val tvOrderHint = TextView(this).apply {
            text = "Порядок столбцов в CSV-файле (сверху вниз = слева направо):"
            textSize = 11f
            setTextColor(Color.parseColor("#8B949E"))
            setPadding(dp(2), 0, dp(2), dp(4))
        }
        screenLoggerOverlay.addView(tvOrderHint)

        val queueScroll = ScrollView(this)
        loggerQueueContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        queueScroll.addView(loggerQueueContainer)
        screenLoggerOverlay.addView(queueScroll, LinearLayout.LayoutParams(-1, 0, 1.1f).apply { bottomMargin = dp(8) })

        tvLoggerLivePreview = TextView(this).apply {
            text = "Выберите группы и нажмите «НАЧАТЬ ЗАПИСЬ»..."
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#79C0FF"))
            background = makeCardBg("#090C10", "#21262D", 10f)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            movementMethod = ScrollingMovementMethod()
        }
        screenLoggerOverlay.addView(tvLoggerLivePreview, LinearLayout.LayoutParams(-1, 0, 0.9f).apply { bottomMargin = dp(8) })

        btnMultiLogToggle = Button(this).apply {
            text = "НАЧАТЬ ЗАПИСЬ В ДОКУМЕНТЫ"
            textSize = 14f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#238636", "#2EA043", 12f)
            setOnClickListener {
                if (!isMultiLogging) startMultiGroupLogging() else stopAndSaveMultiLog()
            }
        }
        screenLoggerOverlay.addView(btnMultiLogToggle, LinearLayout.LayoutParams(-1, dp(50)))
        frameRoot.addView(screenLoggerOverlay, FrameLayout.LayoutParams(-1, -1))

        boostOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.parseColor("#080B10"))
            setPadding(dp(18), dp(8), dp(18), dp(18))
            visibility = View.GONE
            isClickable = true
        }

        tvBoostBigBar = TextView(this).apply {
            text = "0.00 BAR"
            textSize = 54f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#3FB950"))
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(4))
        }
        boostOverlay.addView(tvBoostBigBar)

        pbBoostBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 200
            progress = 70
        }
        boostOverlay.addView(pbBoostBar, LinearLayout.LayoutParams(-1, dp(22)).apply {
            topMargin = dp(4)
            bottomMargin = dp(10)
        })

        tvBoostPeakBar = TextView(this).apply {
            text = "ПИК НАДДУВА: 0.00 BAR"
            textSize = 36f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#E3B341"))
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(4))
        }
        boostOverlay.addView(tvBoostPeakBar)

        tvBoostPeakRpm = TextView(this).apply {
            text = "ПИК ОБОРОТОВ: 0 RPM"
            textSize = 36f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFA657"))
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(12))
        }
        boostOverlay.addView(tvBoostPeakRpm)

        val tvBoostTitle = TextView(this).apply {
            text = "ДАВЛЕНИЕ НАДДУВА 1.8T (ГРУППА 115)"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#8B949E"))
            gravity = Gravity.CENTER
        }
        boostOverlay.addView(tvBoostTitle)

        tvBoostReqAct = TextView(this).apply {
            text = "Запрос (3): --- мбар   |   Факт (4): --- мбар"
            textSize = 16f
            setTextColor(Color.parseColor("#E6EDF3"))
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(6))
        }
        boostOverlay.addView(tvBoostReqAct)

        tvBoostRpm = TextView(this).apply {
            text = "Обороты: --- RPM"
            textSize = 16f
            setTextColor(Color.parseColor("#79C0FF"))
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(16))
        }
        boostOverlay.addView(tvBoostRpm)

        val boostBtnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnResetPeak = Button(this).apply {
            text = "СБРОС ПИКОВ"
            textSize = 13f
            setTextColor(Color.WHITE)
            background = makeCardBg("#21262D", "#484F58", 12f)
            setOnClickListener {
                maxBoostBar = -1.0
                maxRpm = 0.0
                tvBoostPeakBar.text = "ПИК НАДДУВА: 0.00 BAR"
                tvBoostPeakRpm.text = "ПИК ОБОРОТОВ: 0 RPM"
            }
        }
        val btnCloseBoost = Button(this).apply {
            text = "ЗАКРЫТЬ"
            textSize = 13f
            setTextColor(Color.parseColor("#FF7B72"))
            setTypeface(null, Typeface.BOLD)
            background = makeCardBg("#21262D", "#DA3633", 12f)
            setOnClickListener { closeFullScreenBoost() }
        }
        boostBtnRow.addView(btnResetPeak, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(10) })
        boostBtnRow.addView(btnCloseBoost, LinearLayout.LayoutParams(0, dp(48), 1f))
        boostOverlay.addView(boostBtnRow, LinearLayout.LayoutParams(-1, -2))

        frameRoot.addView(boostOverlay, FrameLayout.LayoutParams(-1, -1))
        setContentView(frameRoot)

        val filter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(usbReceiver, filter)
        }

        btnConnect.setOnClickListener { requestUsbConnection() }
        btnDisconnect.setOnClickListener { disconnectEcu() }
        btnReadDtc.setOnClickListener { readFaultCodes() }
        btnClearDtc.setOnClickListener { confirmClearFaultCodes() }
        btnCopyDtc.setOnClickListener { copyDtcToClipboard() }
        btnPollToggle.setOnClickListener { toggleGroupPolling() }
        btnClearLog.setOnClickListener { tvOutput.text = "" }

        btnMinus.setOnClickListener { stepGroup(-1) }
        btnPlus.setOnClickListener { stepGroup(1) }
    }

    private fun stepGroup(delta: Int) {
        val cur = (etGroup.text.toString().toIntOrNull() ?: 1) + delta
        val next = cur.coerceIn(0, 255)
        etGroup.setText(next.toString().padStart(3, '0'))
        if (pollingJob?.isActive == true) {
            pollingJob?.cancel()
            toggleGroupPolling()
        }
    }

    private fun updateConnectionUi(connected: Boolean, statusText: String, ecuText: String) {
        scope.launch(Dispatchers.Main) {
            tvStatus.text = statusText
            tvStatus.setTextColor(Color.parseColor(if (connected) "#3FB950" else "#FF7B72"))
            (viewDotStatus.background as? GradientDrawable)?.setColor(
                Color.parseColor(if (connected) "#3FB950" else "#FF5252")
            )
            tvEcuInfo.text = ecuText
        }
    }

    private fun requestUsbConnection() {
        if (spinnerAdapterType.selectedItemPosition == 1) {
            saveConnectionPrefs(1)
            requestBluetoothElmConnection(forcePicker = false)
            return
        }
        saveConnectionPrefs(0)
        try {
            val manager = getSystemService(Context.USB_SERVICE) as UsbManager
            val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(manager)
            if (drivers.isEmpty()) {
                log("Адаптер CH340/FTDI не найден! Проверьте OTG.")
                Toast.makeText(this, "USB-адаптер не найден", Toast.LENGTH_SHORT).show()
                return
            }
            val driver = drivers.first()
            if (!manager.hasPermission(driver.device)) {
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val permIntent = Intent(ACTION_USB_PERMISSION).apply {
                    setPackage(packageName)
                }
                manager.requestPermission(
                    driver.device,
                    PendingIntent.getBroadcast(this, 0, permIntent, flags)
                )
            } else {
                connectUsbAndEcu()
            }
        } catch (e: Exception) {
            log("USB Err: ${e.message}")
        }
    }

    private fun disconnectEcu() {
        pollingJob?.cancel()
        fastBoostJob?.cancel()
        keepAliveJob?.cancel()
        isConnectedToEcu = false
        activeProtocol = ""
        isBusy.set(false)
        boostOverlay.visibility = View.GONE
        screenDtcOverlay.visibility = View.GONE
        screenLiveOverlay.visibility = View.GONE
        multiLogJob?.cancel()
        isMultiLogging = false
        screenLoggerOverlay.visibility = View.GONE
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        try { usbPort?.close() } catch (_: Exception) {}
        usbPort = null
        try { btSocket?.close() } catch (_: Exception) {}
        btSocket = null
        btIn = null
        btOut = null
        btnPollToggle.text = "СТАРТ ОПРОСА"
        updateConnectionUi(false, "Связь: Отключено", "ЭБУ: отключено")
        log("Соединение закрыто.")
    }

    @SuppressLint("MissingPermission")
    private fun requestBluetoothElmConnection(forcePicker: Boolean = false) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 101)
                Toast.makeText(this, "Разрешите доступ к Bluetooth и нажмите Подключить снова", Toast.LENGTH_LONG).show()
                return
            }
        }
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = btManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            Toast.makeText(this, "Включите Bluetooth на смартфоне", Toast.LENGTH_SHORT).show()
            return
        }

        val paired = adapter.bondedDevices?.toList().orEmpty()
        if (paired.isEmpty()) {
            Toast.makeText(this, "Нет сопряжённых устройств. Сначала привяжите OBDII/ELM327 в настройках Bluetooth", Toast.LENGTH_LONG).show()
            return
        }

        val savedAddr = getSavedBtAddress()
        if (!forcePicker && !savedAddr.isNullOrBlank()) {
            val savedDevice = paired.firstOrNull { it.address.equals(savedAddr, ignoreCase = true) }
            if (savedDevice != null) {
                log("Используем сохранённый BT-адаптер: ${savedDevice.name ?: "ELM327"} (${savedDevice.address})")
                connectBluetoothElmAndEcu(savedDevice)
                return
            } else {
                log("Сохранённый BT-адаптер ($savedAddr) не найден среди сопряжённых — выберите устройство.")
            }
        }

        val names = paired.map { "${it.name ?: "Устройство"} (${it.address})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Выберите адаптер ELM327")
            .setItems(names) { _, which ->
                val chosen = paired[which]
                saveConnectionPrefs(1, chosen.address)
                refreshBtDeviceHint()
                connectBluetoothElmAndEcu(chosen)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    @SuppressLint("MissingPermission")
    private fun connectBluetoothElmAndEcu(device: BluetoothDevice) {
        pollingJob?.cancel()
        fastBoostJob?.cancel()
        keepAliveJob?.cancel()
        isConnectedToEcu = false
        isBusy.set(false)
        saveConnectionPrefs(1, device.address)
        refreshBtDeviceHint()
        spinnerModule.setSelection(0)

        scope.launch(Dispatchers.IO) {
            try {
                updateConnectionUi(true, "BT: Подключение к ${device.name}...", "Инициализация ELM327...")
                log("BT Connect to ${device.name} (${device.address})...")

                try { btSocket?.close() } catch (_: Exception) {}
                val sock = device.createRfcommSocketToServiceRecord(SPP_UUID)
                sock.connect()
                btSocket = sock
                btIn = sock.inputStream
                btOut = sock.outputStream

                sendElmAtCommand("ATZ", 1200)
                sendElmAtCommand("ATE0", 400)
                sendElmAtCommand("ATL0", 400)
                sendElmAtCommand("ATS0", 400)
                sendElmAtCommand("ATH0", 400)
                sendElmAtCommand("ATSP5", 500)
                sendElmAtCommand("ATAT0", 400)
                sendElmAtCommand("ATST1E", 300)
                sendElmAtCommand("ATSH8110F1", 400)
                sendElmAtCommand("ATWM8110F13E", 400)

                val initTest = sendElmAtCommand("81", 1200)
                log("ELM KWP Start RX: $initTest")

                if (initTest.contains("C1") || initTest.contains("OK") || initTest.contains("BUS INIT: OK")) {
                    initKwp2000SessionOverElm()
                } else {
                    sendElmAtCommand("ATSP4", 300)
                    val slowTest = sendElmAtCommand("81", 2800)
                    log("ELM 5-Baud RX: $slowTest")
                    if (slowTest.contains("C1") || slowTest.contains("BUS INIT: OK")) {
                        initKwp2000SessionOverElm()
                    } else {
                        updateConnectionUi(false, "BT: ЭБУ 1.8T не ответил", "Проверьте зажигание и чип ELM327 v1.5")
                    }
                }
            } catch (e: Exception) {
                log("BT Err: ${e.message}")
                updateConnectionUi(false, "BT: Ошибка соединения", "${e.message}")
            }
        }
    }

    private suspend fun initKwp2000SessionOverElm() {
        activeProtocol = "KWP2000"
        isConnectedToEcu = true

        sendKwp2000Payload(byteArrayOf(0x10, 0x89.toByte()))
        val vagPart = readKwp2000IdField(0x9B)
        val vagSwVer = readKwp2000IdField(0x9A)
        val boschHw = readKwp2000IdField(0x92)
        val boschSw = readKwp2000IdField(0x94)
        val flashInfo = readKwp2000FlashInfo()

        val combinedId = "$vagPart $vagSwVer $boschHw $boschSw"
        val detectedEng = detectAndApplyEngineProfile("KWP2000", combinedId)

        lastEcuFullReport = buildString {
            appendLine("• Адаптер: Bluetooth ELM327 v1.5")
            appendLine("• Определённый ДВС: 1.8T $detectedEng")
            appendLine("• Номер ЭБУ VAG (9B): ${vagPart.ifEmpty { "н/д" }}")
            appendLine("• Версия ПО VAG (9A): ${vagSwVer.ifEmpty { "н/д" }}")
            appendLine("• Номер железа Bosch HW (92): ${boschHw.ifEmpty { "н/д" }}")
            appendLine("• Номер прошивки Bosch SW (94): ${boschSw.ifEmpty { "н/д" }}")
            if (flashInfo.isNotEmpty()) appendLine("• Статус флеш-памяти (9C): $flashInfo")
        }.trim()

        val shortTitle = buildString {
            if (vagPart.isNotEmpty()) append(vagPart) else append("1.8T $detectedEng")
            if (boschSw.isNotEmpty()) append(" | SW: $boschSw")
            append(" | $detectedEng (BT ELM327)")
        }
        updateConnectionUi(true, "BT ELM327: KWP2000 [$detectedEng]", "ЭБУ: $shortTitle")
        log("Подключено по Bluetooth ELM327!\n$lastEcuFullReport")
    }

    private fun connectUsbAndEcu() {
        pollingJob?.cancel()
        keepAliveJob?.cancel()
        isConnectedToEcu = false
        isBusy.set(false)

        val selectedPos = spinnerModule.selectedItemPosition
        val moduleName = modules[selectedPos].first
        val address = modules[selectedPos].second

        scope.launch(Dispatchers.IO) {
            try {
                val manager = getSystemService(Context.USB_SERVICE) as UsbManager
                val driver = UsbSerialProber.getDefaultProber().findAllDrivers(manager).firstOrNull() ?: return@launch
                val connection = manager.openDevice(driver.device) ?: return@launch

                try { usbPort?.close() } catch (_: Exception) {}
                val port = driver.ports.first()
                port.open(connection)
                usbPort = port

                kwp2000TargetAddr = if (address == 0x02) 0x18 else 0x10
                updateConnectionUi(true, "USB: Подключен (${driver.device.productName ?: "FTDI/KKL"})", "Подключение к $moduleName...")
                log("Init 0x${address.toString(16).uppercase()} ($moduleName)...")

                val sync = performFastOr5BaudInit(port, address)
                val idx55 = sync.indexOf(0x55.toByte())
                if (idx55 == -1 || sync.size < idx55 + 3) {
                    updateConnectionUi(false, "USB: Нет ответа от блока", "Проверьте зажигание и линию K-Line")
                    log("Блок 0x${address.toString(16).uppercase()} не ответил.")
                    return@launch
                }

                val kw1 = sync[idx55 + 1].toInt() and 0xFF
                val kw2 = sync[idx55 + 2].toInt() and 0xFF
                log("Keywords: %02X %02X".format(kw1, kw2))

                delay(30)
                val invKw2 = (kw2 xor 0xFF).toByte()
                port.write(byteArrayOf(invKw2), 100)
                delay(15)
                port.read(ByteArray(32), 30)

                val looksLikeKwp2000 = (address == 0x01 || address == 0x02) && (kw2 == 0x8F || kw1 == 0xEF || kw1 == 0xE9)
                if (looksLikeKwp2000) {
                    val probe = sendKwp2000Payload(byteArrayOf(0x10, 0x89.toByte()))
                    val hasPositiveKwp2000 = probe.contains(0x50.toByte()) && !probe.contains(0x7F.toByte())
                    if (hasPositiveKwp2000) {
                        initKwp2000Session(port)
                    } else {
                        log("KWP2000 probe (${probe.toHex()}) без 0x50 -> KWP1281 (переподключите при сбое синхры)")
                        initKwp1281Session(port, address)
                    }
                } else {
                    initKwp1281Session(port, address)
                }
            } catch (e: Exception) {
                log("Ошибка подключения: ${e.message}")
            }
        }
    }

    private fun toVag5BaudByte(address: Int): Int {
        val low7 = address and 0x7F
        val ones = Integer.bitCount(low7)
        return if (ones % 2 == 0) (low7 or 0x80) else low7
    }

    private suspend fun performFastOr5BaudInit(port: UsbSerialPort, address: Int): ByteArray {
        val methods = if (address == 0x01) {
            listOf("M2A: VAG-5Baud (RTS=0)", "M3: FastInit", "M2B: VAG-5Baud (RTS=1)")
        } else {
            listOf("M2A: VAG-5Baud (RTS=0)", "M2B: VAG-5Baud (RTS=1)", "M2C: VAG-5Baud-Inv (RTS=0)")
        }
        for (m in methods) {
            log("Пробуждение: $m...")
            val res = when {
                m.startsWith("M3") -> tryFastInit(port, address)
                m.startsWith("M2A") -> try5BaudHardwareBreak(port, address, rtsState = false)
                m.startsWith("M2B") -> try5BaudHardwareBreak(port, address, rtsState = true)
                else -> try5BaudHardwareBreak(port, address, rtsState = false, invertBits = true)
            }
            if (res.contains(0x55.toByte())) return res
            if (address == 0x46 && res.isNotEmpty()) {
                log("0x46 diag ($m): raw=${res.toHex()}, xorFF=${res.map { "%02X".format((it.toInt() xor 0xFF) and 0xFF) }.joinToString(" ")}")
            }
            delay(500)
        }
        return byteArrayOf()
    }

    private suspend fun tryFastInit(port: UsbSerialPort, address: Int): ByteArray {
        if (address != 0x01) return byteArrayOf()
        try {
            port.dtr = true
            port.rts = false
        } catch (_: Exception) {}
        port.setParameters(10400, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        delay(300)
        port.read(ByteArray(256), 10)

        port.setParameters(2400, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        port.write(ByteArray(6) { 0x00 }, 50)
        delay(25)
        port.setParameters(10400, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        delay(25)
        port.read(ByteArray(128), 5)

        val fastStart = byteArrayOf(0x81.toByte(), 0x10, 0xF1.toByte(), 0x81.toByte(), 0x03)
        port.write(fastStart, 100)
        delay(60)

        val buf = ByteArray(64)
        val total = mutableListOf<Byte>()
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 400) {
            val r = try { port.read(buf, 40) } catch (_: Exception) { 0 }
            if (r > 0) {
                for (i in 0 until r) total.add(buf[i])
            } else if (total.size > fastStart.size) {
                break
            }
        }
        return if (total.contains(0xC1.toByte())) byteArrayOf(0x55, 0xEF.toByte(), 0x8F.toByte()) else byteArrayOf()
    }

    private suspend fun try5BaudHardwareBreak(port: UsbSerialPort, address: Int, rtsState: Boolean, invertBits: Boolean = false): ByteArray {
        return try {
            val wakeByte = toVag5BaudByte(address)
            log("5-baud addr 0x%02X -> wire byte 0x%02X".format(address, wakeByte))

            port.dtr = true
            port.rts = rtsState
            port.setParameters(9600, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            port.setBreak(false)
            delay(350)
            port.read(ByteArray(256), 10)

            val bits = IntArray(10)
            bits.set(0, 0)
            for (i in 0..7) bits.set(i + 1, (wakeByte shr i) and 1)
            bits.set(9, 1)

            for (b in 0..9) {
                val t0 = System.nanoTime()
                val isLow = if (invertBits) (bits.get(b) != 0) else (bits.get(b) == 0)
                port.setBreak(isLow)
                val targetNs = 200_000_000L
                while (System.nanoTime() - t0 < targetNs) {
                    delay(2)
                }
            }
            port.setBreak(false)
            delay(20)
            port.setParameters(10400, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            try { port.purgeHwBuffers(true, true) } catch (_: Exception) {}
            waitForSync55(port, 1600)
        } catch (e: Exception) {
            try { port.setBreak(false) } catch (_: Exception) {}
            log("Break err: ${e.message}")
            byteArrayOf()
        }
    }

    private suspend fun try5BaudUart50Baud(port: UsbSerialPort, address: Int): ByteArray {
        return try {
            val wakeByte = toVag5BaudByte(address)
            port.dtr = true
            port.rts = false
            port.setParameters(10400, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            delay(350)
            port.read(ByteArray(256), 10)

            port.setParameters(50, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            val bits = IntArray(10)
            bits.set(0, 0)
            for (i in 0..7) bits.set(i + 1, (wakeByte shr i) and 1)
            bits.set(9, 1)

            for (b in 0..9) {
                val tStart = System.nanoTime()
                if (bits.get(b) == 0) {
                    port.write(byteArrayOf(0x00), 180)
                }
                while (System.nanoTime() - tStart < 200_000_000L) {
                    delay(2)
                }
            }
            port.setParameters(10400, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            waitForSync55(port, 900)
        } catch (e: Exception) {
            log("50Baud err: ${e.message}")
            byteArrayOf()
        }
    }

    private suspend fun waitForSync55(port: UsbSerialPort, timeoutMs: Int): ByteArray {
        val collected = mutableListOf<Byte>()
        val buf = ByteArray(64)
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            val n = try { port.read(buf, 30) } catch (_: Exception) { 0 }
            if (n > 0) {
                for (i in 0 until n) collected.add(buf[i])
                val idx55 = collected.indexOf(0x55.toByte())
                if (idx55 != -1 && collected.size >= idx55 + 3) break
            }
        }
        val arr = collected.toByteArray()
        if (arr.isNotEmpty()) {
            val shiftedTag = if (!arr.contains(0x55.toByte()) && (arr.contains(0xB5.toByte()) || arr.contains(0x95.toByte()))) {
                " [возможен сдвиг/инверсия 0x55]"
            } else ""
            log("Probe RX: ${arr.toHex()}$shiftedTag")
        }
        return arr
    }

    private suspend fun initKwp2000Session(port: UsbSerialPort) {
        try { port.read(ByteArray(32), 120) } catch (_: Exception) {}
        delay(40)
        sendKwp2000Payload(byteArrayOf(0x10, 0x89.toByte()))
        activeProtocol = "KWP2000"
        isConnectedToEcu = true

        val vagPart = readKwp2000IdField(0x9B)
        val vagSwVer = readKwp2000IdField(0x9A)
        val boschHw = readKwp2000IdField(0x92)
        val boschSw = readKwp2000IdField(0x94)
        val flashInfo = readKwp2000FlashInfo()

        val isTcuKwp = (kwp2000TargetAddr == 0x18)
        val combinedId = "$vagPart $vagSwVer $boschHw $boschSw"
        val detectedEng = if (isTcuKwp) "АКПП 5HP19" else detectAndApplyEngineProfile("KWP2000", combinedId)

        lastEcuFullReport = buildString {
            appendLine(if (isTcuKwp) "• Блок: АКПП (адрес KWP2000 0x18)" else "• Определённый ДВС: 1.8T $detectedEng")
            appendLine("• Номер ЭБУ VAG (9B): ${vagPart.ifEmpty { "н/д" }}")
            appendLine("• Версия ПО VAG (9A): ${vagSwVer.ifEmpty { "н/д" }}")
            appendLine("• Номер железа Bosch HW (92): ${boschHw.ifEmpty { "н/д" }}")
            appendLine("• Номер прошивки Bosch SW (94): ${boschSw.ifEmpty { "н/д" }}")
            if (flashInfo.isNotEmpty()) appendLine("• Статус флеш-памяти (9C): $flashInfo")
        }.trim()

        val shortTitle = buildString {
            if (vagPart.isNotEmpty()) append(vagPart) else append(detectedEng)
            if (boschSw.isNotEmpty()) append(" | SW: $boschSw")
            append(" | $detectedEng (нажмите для инфо)")
        }

        updateConnectionUi(true, "Связь: KWP2000 [$detectedEng]", "ЭБУ: $shortTitle")
        log("Подключено KWP2000 ($detectedEng)! Данные прошивки:\n$lastEcuFullReport")

        keepAliveJob = scope.launch(Dispatchers.IO) {
            while (isActive && isConnectedToEcu) {
                delay(2000)
                if (!isBusy.get() && pollingJob?.isActive != true) {
                    sendKwp2000Payload(byteArrayOf(0x3E))
                }
            }
        }
    }

    private suspend fun readKwp2000IdField(localId: Int): String {
        val resp = sendKwp2000Payload(byteArrayOf(0x1A, localId.toByte()))
        val idx5A = resp.indexOf(0x5A.toByte())
        if (idx5A == -1 || resp.size <= idx5A + 2) return ""
        return extractPrintableAscii(resp.sliceArray((idx5A + 2) until resp.size))
    }

    private suspend fun readKwp2000FlashInfo(): String {
        val resp = sendKwp2000Payload(byteArrayOf(0x1A, 0x9C.toByte()))
        val idx5A = resp.indexOf(0x5A.toByte())
        if (idx5A == -1 || resp.size < idx5A + 4) return ""
        val attempts = resp[idx5A + 2].toInt() and 0xFF
        val success = resp[idx5A + 3].toInt() and 0xFF
        return "попыток: $attempts, успешных записей: $success"
    }

    private fun showEcuFullInfoDialog() {
        val infoText = if (lastEcuFullReport.isNotEmpty()) {
            lastEcuFullReport
        } else {
            tvEcuInfo.text.toString()
        }
        AlertDialog.Builder(this)
            .setTitle("Идентификация ЭБУ и прошивки")
            .setMessage(infoText)
            .setPositiveButton("Копировать") { _, _ ->
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("VAG ECU Info", infoText))
                Toast.makeText(this, "Данные ЭБУ скопированы", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun extractKwp2000ResponseFrame(raw: ByteArray, requestPacket: ByteArray): ByteArray {
        if (raw.isEmpty()) return byteArrayOf()

        // Ищем начало ответа от ЭБУ (0x10 -> 0xF1) с заголовком 0x80..0x8F или негативный ответ 0x7F
        for (i in 0 until raw.size) {
            val b0 = raw[i].toInt() and 0xFF
            if (b0 in 0x80..0x8F && i + 2 < raw.size) {
                val tgt = raw[i + 1].toInt() and 0xFF
                val src = raw[i + 2].toInt() and 0xFF
                if (tgt == 0xF1 && src == kwp2000TargetAddr) {
                    val dataLen = b0 and 0x3F
                    val totalLen = 3 + dataLen + 1
                    if (i + totalLen <= raw.size) {
                        val candidate = raw.sliceArray(i until (i + totalLen))
                        val csCalc = (0 until (candidate.size - 1)).sumOf { candidate[it].toInt() and 0xFF } and 0xFF
                        val csGot = candidate.last().toInt() and 0xFF
                        if (csCalc == csGot) {
                            return candidate
                        }
                    }
                }
            }
        }

        // Если заголовок/КС не совпали, пробуем отбросить точное эхо запроса в начале
        val withoutEcho = stripEcho(requestPacket, raw)
        if (withoutEcho.isNotEmpty()) return withoutEcho
        return byteArrayOf()
    }

    private fun expectedKwp2000FrameLength(bytes: ByteArray): Int? {
        for (i in 0 until bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            if (b0 in 0x80..0x8F && i + 2 < bytes.size) {
                val tgt = bytes[i + 1].toInt() and 0xFF
                val src = bytes[i + 2].toInt() and 0xFF
                if (tgt == 0xF1 && src == kwp2000TargetAddr) {
                    val dataLen = b0 and 0x3F
                    return i + 3 + dataLen + 1
                }
            }
        }
        return null
    }

    private suspend fun sendKwp2000Payload(payload: ByteArray, fastMode: Boolean = false): ByteArray {
        if (isBluetoothMode && btSocket?.isConnected == true) {
            return sendKwp2000OverElm(payload, fastMode)
        }
        val port = usbPort ?: return byteArrayOf()

        val isIdRequest = payload.isNotEmpty() && (payload[0].toInt() and 0xFF) == 0x1A
        val overallTimeoutMs = when {
            isIdRequest -> 900L
            fastMode -> 150L
            else -> 380L
        }
        val readSliceTimeoutMs = if (fastMode) 8 else 20

        while (!isBusy.compareAndSet(false, true)) {
            if (!fastMode) delay(3) else yield()
        }
        return try {
            val hdr = byteArrayOf((0x80 or payload.size).toByte(), kwp2000TargetAddr.toByte(), 0xF1.toByte()) + payload
            val cs = (hdr.sumOf { it.toInt() and 0xFF } and 0xFF).toByte()
            val packet = hdr + cs

            if (!fastMode) {
                val drainBuf = ByteArray(256)
                try { port.read(drainBuf, 5) } catch (_: Exception) {}
            }

            port.write(packet, 80)
            if (!fastMode) delay(12)

            val buf = ByteArray(256)
            val total = mutableListOf<Byte>()
            val start = System.currentTimeMillis()
            var expectedTotalLen: Int? = null

            while (System.currentTimeMillis() - start < overallTimeoutMs) {
                val r = try { port.read(buf, readSliceTimeoutMs) } catch (_: Exception) { 0 }
                if (r > 0) {
                    for (i in 0 until r) total.add(buf[i])
                    if (expectedTotalLen == null) {
                        expectedTotalLen = expectedKwp2000FrameLength(total.toByteArray())
                    }
                    val targetLen = expectedTotalLen
                    if (targetLen != null && total.size >= targetLen) {
                        break
                    }
                } else {
                    val targetLen = expectedTotalLen
                    if (targetLen != null && total.size >= targetLen) {
                        break
                    }
                    val settleMs = if (fastMode) 45L else 140L
                    if (total.size > packet.size + 4 && System.currentTimeMillis() - start > settleMs) {
                        break
                    }
                }
            }

            val frame = extractKwp2000ResponseFrame(total.toByteArray(), packet)
            if (frame.size >= 5) {
                val b0 = frame[0].toInt() and 0xFF
                if (b0 in 0x80..0x8F && (frame[1].toInt() and 0xFF) == 0xF1 && (frame[2].toInt() and 0xFF) == kwp2000TargetAddr) {
                    return frame.sliceArray(3 until (frame.size - 1))
                }
            }
            frame
        } catch (_: Exception) {
            byteArrayOf()
        } finally {
            isBusy.set(false)
        }
    }

    private suspend fun sendKwp2000OverElm(payload: ByteArray, fastMode: Boolean = false): ByteArray {
        val hexCmd = payload.joinToString("") { "%02X".format(it) }
        val isIdRequest = payload.isNotEmpty() && (payload[0].toInt() and 0xFF) == 0x1A
        val elmTimeout = when {
            isIdRequest -> 1100
            fastMode -> 180
            else -> 450
        }
        var raw = sendElmAtCommand(hexCmd, elmTimeout, fastMode)

        if (!fastMode && (raw.isBlank() || raw.contains("NO DATA", true) || raw.contains("ERROR", true))) {
            sendElmAtCommand("ATPC", 300)
            delay(50)
            sendElmAtCommand("ATSH8110F1", 300)
            val wake = sendElmAtCommand("81", 1200)
            if (wake.contains("C1", true) || wake.contains("50", true) || wake.contains("BUS INIT: OK", true)) {
                sendElmAtCommand("1089", 600)
                sendElmAtCommand("ATWM8110F13E", 300)
                raw = sendElmAtCommand(hexCmd, 900)
            }
        }

        val cleanHex = raw.replace("SEARCHING...", "", true)
            .replace("BUS INIT: OK", "", true)
            .replace("OK", "", true)
            .replace(">", "")
            .replace(Regex("[^0-9A-Fa-f]"), "")

        if (cleanHex.length < 2) return byteArrayOf()
        val evenLen = cleanHex.length and 0xFFFE
        val out = ByteArray(evenLen / 2)
        for (i in 0 until evenLen step 2) {
            out[i / 2] = cleanHex.substring(i, i + 2).toInt(16).toByte()
        }
        return out
    }

    private suspend fun sendElmAtCommand(cmd: String, timeoutMs: Int, fastMode: Boolean = false): String {
        val outS = btOut ?: return ""
        val inS = btIn ?: return ""
        return try {
            while (inS.available() > 0) inS.read()
            outS.write("$cmd\r".toByteArray(Charsets.US_ASCII))
            outS.flush()

            val sb = StringBuilder()
            val t0 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t0 < timeoutMs) {
                if (inS.available() > 0) {
                    val ch = inS.read()
                    if (ch == -1) break
                    if (ch.toChar() == '>') break
                    sb.append(ch.toChar())
                } else {
                    if (fastMode) yield() else delay(3)
                }
            }
            sb.toString().trim()
        } catch (_: Exception) {
            ""
        }
    }

    private suspend fun initKwp1281Session(port: UsbSerialPort, address: Int) {
        activeProtocol = "KWP1281"
        isConnectedToEcu = true
        kwp1281Seq = 0x01

        val infoParts = mutableListOf<String>()
        for (attempt in 0 until 8) {
            val block = readKwp1281Block(port) ?: break
            if (block.first == 0x09) break
            if (block.first == 0xF6 || block.first == 0x00) {
                val text = extractPrintableAscii(block.second)
                if (text.isNotEmpty()) infoParts.add(text)
            }
            delay(15)
            sendKwp1281Block(port, 0x09, byteArrayOf())
        }

        val fullId = infoParts.joinToString(" | ").ifEmpty { "Блок 0x${address.toString(16).uppercase()}" }
        val engineTag = if (address == 0x01) {
            val eng = detectAndApplyEngineProfile("KWP1281", fullId)
            " [1.8T $eng]"
        } else {
            ""
        }
        updateConnectionUi(true, "Связь: KWP1281 Активна$engineTag", "ЭБУ: $fullId")
        log("Подключено KWP1281: $fullId$engineTag")

        keepAliveJob = scope.launch(Dispatchers.IO) {
            while (isActive && isConnectedToEcu) {
                delay(600)
                if (!isBusy.get() && pollingJob?.isActive != true) {
                    if (isBusy.compareAndSet(false, true)) {
                        try {
                            sendKwp1281Block(port, 0x09, byteArrayOf())
                            readKwp1281Block(port)
                        } catch (_: Exception) {
                        } finally {
                            isBusy.set(false)
                        }
                    }
                }
            }
        }
    }

    private suspend fun sendKwp1281Block(port: UsbSerialPort, title: Int, data: ByteArray, fastMode: Boolean = false): Boolean {
        return try {
            val len = 3 + data.size
            val frame = ByteArray(len + 1)
            frame.set(0, len.toByte())
            frame.set(1, kwp1281Seq.toByte())
            frame.set(2, title.toByte())
            for (i in data.indices) frame.set(3 + i, data[i])
            frame.set(len, 0x03)

            kwp1281Seq = (kwp1281Seq + 1) and 0xFF
            if (kwp1281Seq == 0) kwp1281Seq = 1

            if (!fastMode) {
                try { port.read(ByteArray(64), 3) } catch (_: Exception) {}
            }
            val rx = ByteArray(16)
            val stepTimeoutMs = if (fastMode) 35L else 80L
            val readSliceMs = if (fastMode) 4 else 10
            for (i in frame.indices) {
                port.write(byteArrayOf(frame[i]), 35)
                if (!fastMode) delay(2)
                val expectBytes = if (i < frame.lastIndex) 2 else 1
                var got = 0
                val t0 = System.currentTimeMillis()
                while (got < expectBytes && System.currentTimeMillis() - t0 < stepTimeoutMs) {
                    val r = port.read(rx, readSliceMs)
                    if (r > 0) got += r
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun readKwp1281Block(port: UsbSerialPort, fastMode: Boolean = false): Pair<Int, ByteArray>? {
        return try {
            val raw = mutableListOf<Byte>()
            val buf = ByteArray(64)
            var blockLen = -1
            val overallTimeoutMs = if (fastMode) 280L else 650L
            val readSliceMs = if (fastMode) 8 else 20
            val start = System.currentTimeMillis()
            while (System.currentTimeMillis() - start < overallTimeoutMs) {
                val r = port.read(buf, readSliceMs)
                if (r > 0) {
                    for (i in 0 until r) {
                        val b = buf[i]
                        if (blockLen == -1) {
                            val candidateLen = b.toInt() and 0xFF
                            if (candidateLen < 3 || candidateLen > 64) continue
                            blockLen = candidateLen
                        }
                        raw.add(b)
                        if (raw.size <= blockLen) {
                            val comp = ((b.toInt() and 0xFF) xor 0xFF).toByte()
                            port.write(byteArrayOf(comp), 25)
                            if (!fastMode) {
                                delay(1)
                                port.read(ByteArray(8), 4)
                            }
                        }
                    }
                    if (blockLen != -1 && raw.size >= blockLen + 1) break
                }
            }
            if (raw.size < 4) return null
            kwp1281Seq = ((raw.get(1).toInt() and 0xFF) + 1) and 0xFF
            val title = raw.get(2).toInt() and 0xFF
            val payload = if (raw.size > 4) raw.subList(3, raw.size - 1).toByteArray() else byteArrayOf()
            Pair(title, payload)
        } catch (_: Exception) {
            null
        }
    }

    private fun renderDtcCards(items: List<Triple<String, Boolean, String>>) {
        scope.launch(Dispatchers.Main) {
            val d = resources.displayMetrics.density
            fun dp(v: Int) = (v * d).toInt()
            dtcListContainer.removeAllViews()

            if (items.isEmpty()) {
                tvDtcSummary.text = "Ошибок не обнаружено (0 DTC)"
                lastDtcReport = "Ошибок нет"
                val okCard = TextView(this@MainActivity).apply {
                    text = "✓ Неисправностей в памяти блока нет"
                    textSize = 14f
                    setTextColor(Color.parseColor("#3FB950"))
                    background = makeCardBg("#161B22", "#2EA043", 12f)
                    setPadding(dp(14), dp(14), dp(14), dp(14))
                }
                dtcListContainer.addView(okCard)
                return@launch
            }

            tvDtcSummary.text = "Найдено ошибок: ${items.size}"
            val reportLines = mutableListOf<String>()
            for ((code, isActiveErr, desc) in items) {
                val badge = if (isActiveErr) "АКТИВНАЯ" else "СПОРАДИЧЕСКАЯ"
                reportLines.add("$code [$badge] — $desc")

                val card = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    background = makeCardBg("#161B22", if (isActiveErr) "#DA3633" else "#D29922", 12f)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }
                val head = TextView(this@MainActivity).apply {
                    text = "$code  •  $badge"
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor(if (isActiveErr) "#FF7B72" else "#E3B341"))
                }
                val body = TextView(this@MainActivity).apply {
                    text = desc
                    textSize = 13f
                    setTextColor(Color.parseColor("#E6EDF3"))
                    setPadding(0, dp(4), 0, 0)
                }
                card.addView(head)
                card.addView(body)
                dtcListContainer.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            }
            lastDtcReport = reportLines.joinToString("\n")
        }
    }

    private fun readFaultCodes() {
        if (!isConnectedToEcu) {
            Toast.makeText(this, "Сначала подключитесь к ЭБУ", Toast.LENGTH_SHORT).show()
            return
        }
        pollingJob?.cancel()
        btnPollToggle.text = "СТАРТ ОПРОСА"
        scope.launch(Dispatchers.IO) {
            val found = mutableListOf<Triple<String, Boolean, String>>()
            val seenCodes = mutableSetOf<String>()

            if (activeProtocol == "KWP2000") {
                val mainResp = sendKwp2000Payload(byteArrayOf(0x18, 0x00, 0xFF.toByte(), 0x00))
                parseKwp2000DtcBuffer(mainResp, isPendingPass = false, found = found, seenCodes = seenCodes)

                delay(40)
                val pendResp = sendKwp2000Payload(byteArrayOf(0x18, 0x02, 0xFF.toByte(), 0x00))
                parseKwp2000DtcBuffer(pendResp, isPendingPass = true, found = found, seenCodes = seenCodes)

                renderDtcCards(found)
            } else if (activeProtocol == "KWP1281") {
                val port = usbPort ?: return@launch
                while (!isBusy.compareAndSet(false, true)) delay(10)
                try {
                    sendKwp1281Block(port, 0x07, byteArrayOf())
                    for (i in 0 until 10) {
                        val block = readKwp1281Block(port) ?: break
                        if (block.first == 0x09) break
                        if (block.first == 0xFC) {
                            val d = block.second
                            var p = 0
                            while (p + 2 < d.size) {
                                val code = ((d[p].toInt() and 0xFF) shl 8) or (d[p + 1].toInt() and 0xFF)
                                val st = d[p + 2].toInt() and 0xFF
                                if (code != 0xFFFF) {
                                    val cStr = code.toString().padStart(5, '0')
                                    val isInterm = (st and 0x80) != 0
                                    found.add(Triple(cStr, !isInterm, vagDtcDict[cStr] ?: "Ошибка VAG KWP1281"))
                                }
                                p += 3
                            }
                        }
                        delay(15)
                        sendKwp1281Block(port, 0x09, byteArrayOf())
                    }
                    renderDtcCards(found)
                } finally {
                    isBusy.set(false)
                }
            }
        }
    }

    private fun parseKwp2000DtcBuffer(
        resp: ByteArray,
        isPendingPass: Boolean,
        found: MutableList<Triple<String, Boolean, String>>,
        seenCodes: MutableSet<String>
    ) {
        var searchFrom = 0
        while (searchFrom < resp.size) {
            val idx = resp.drop(searchFrom).indexOf(0x58.toByte())
            if (idx == -1) break
            val absIdx = searchFrom + idx
            if (absIdx + 1 >= resp.size) break

            val count = resp[absIdx + 1].toInt() and 0xFF
            var pos = absIdx + 2
            for (i in 0 until count) {
                if (pos + 2 < resp.size) {
                    val hi = resp[pos].toInt() and 0xFF
                    val lo = resp[pos + 1].toInt() and 0xFF
                    val st = resp[pos + 2].toInt() and 0xFF

                    val codeStr = formatObdOrVagCode(hi, lo)
                    if (seenCodes.add(codeStr)) {
                        val isInterm = isPendingPass || ((st and 0x04) != 0) || ((st and 0x80) != 0 && (st and 0x01) == 0)
                        val baseDesc = vagDtcDict[codeStr] ?: "Ошибка VAG (статус %02X)".format(st)
                        val fullDesc = if (isPendingPass) "[ОЖИДАЮЩАЯ / PENDING] $baseDesc" else baseDesc
                        found.add(Triple(codeStr, !isInterm, fullDesc))
                    }
                    pos += 3
                }
            }
            searchFrom = pos.coerceAtLeast(absIdx + 2)
        }
    }

    private fun formatObdOrVagCode(hi: Int, lo: Int): String {
        val raw16 = (hi shl 8) or lo
        if (raw16 in 0x4000..0x4E1F && (hi and 0x30) >= 0x20) {
            val vag5 = raw16.toString().padStart(5, '0')
            if (vagDtcDict.containsKey(vag5)) return vag5
        }
        val prefix = when ((hi shr 6) and 0x03) {
            0 -> "P"
            1 -> "C"
            2 -> "B"
            else -> "U"
        }
        return String.format(Locale.US, "%s%d%X%X%X", prefix, (hi shr 4) and 0x03, hi and 0x0F, (lo shr 4) and 0x0F, lo and 0x0F)
    }

    private fun confirmClearFaultCodes() {
        if (!isConnectedToEcu) {
            Toast.makeText(this, "Сначала подключитесь к ЭБУ", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Сброс ошибок")
            .setMessage("Очистить память неисправностей выбранного блока? (Рекомендуется заглушить двигатель при включённом зажигании)")
            .setPositiveButton("Стереть") { _, _ -> clearFaultCodes() }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun clearFaultCodes() {
        pollingJob?.cancel()
        btnPollToggle.text = "СТАРТ ОПРОСА"
        scope.launch(Dispatchers.IO) {
            if (activeProtocol == "KWP2000") {
                var resp = sendKwp2000Payload(byteArrayOf(0x14, 0xFF.toByte(), 0x00))
                if (resp.contains(0x78.toByte()) && !resp.contains(0x54.toByte())) {
                    delay(350)
                    val extra = ByteArray(128)
                    val n = try { usbPort?.read(extra, 450) ?: 0 } catch (_: Exception) { 0 }
                    if (n > 0) resp += extra.copyOf(n)
                }
                if (resp.contains(0x54.toByte())) {
                    log("Команда сброса KWP2000 принята ЭБУ, перечитываем остаток ошибок...")
                    delay(250)
                    readFaultCodes()
                } else {
                    log("Ответ сброса: ${resp.toHex()} — проверяем актуальные ошибки...")
                    delay(200)
                    readFaultCodes()
                }
            } else if (activeProtocol == "KWP1281") {
                val port = usbPort ?: return@launch
                while (!isBusy.compareAndSet(false, true)) delay(10)
                try {
                    sendKwp1281Block(port, 0x05, byteArrayOf())
                    val resp = readKwp1281Block(port)
                    if (resp?.first == 0x09) {
                        log("Команда сброса KWP1281 принята ЭБУ, перечитываем остаток ошибок...")
                    } else {
                        log("Ответ сброса KWP1281: title=0x%02X — проверяем остаток ошибок...".format(resp?.first ?: -1))
                    }
                } finally {
                    isBusy.set(false)
                }
                delay(250)
                readFaultCodes()
            }
        }
    }

    private fun copyDtcToClipboard() {
        if (lastDtcReport.isEmpty()) return
        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText("VAG DTC", lastDtcReport))
        Toast.makeText(this, "Ошибки скопированы", Toast.LENGTH_SHORT).show()
    }

    private fun toggleGroupPolling() {
        if (pollingJob?.isActive == true) {
            pollingJob?.cancel()
            btnPollToggle.text = "СТАРТ ОПРОСА"
            return
        }
        if (!isConnectedToEcu) {
            Toast.makeText(this, "Сначала подключитесь к ЭБУ", Toast.LENGTH_SHORT).show()
            return
        }
        val g = (etGroup.text.toString().toIntOrNull() ?: 1).coerceIn(0, 255)
        btnPollToggle.text = "СТОП ОПРОСА"
        pollingJob = scope.launch(Dispatchers.IO) {
            while (isActive && isConnectedToEcu) {
                if (activeProtocol == "KWP2000") {
                    val resp = sendKwp2000Payload(byteArrayOf(0x21, g.toByte()))
                    val idx = resp.indexOf(0x61.toByte())
                    if (idx != -1 && resp.size > idx + 2) {
                        parseVagTriplets(resp.sliceArray((idx + 2) until resp.size))
                    } else {
                        log("KWP2000 гр.%03d: нет данных (rx=${resp.toHex()})".format(g))
                        delay(250)
                    }
                    delay(20)
                } else if (activeProtocol == "KWP1281") {
                    val port = usbPort ?: break
                    if (isBusy.compareAndSet(false, true)) {
                        try {
                            val sentOk = sendKwp1281Block(port, 0x29, byteArrayOf(g.toByte()))
                            if (!sentOk) {
                                log("KWP1281: ошибка отправки запроса группы %03d".format(g))
                            } else {
                                val block = readKwp1281Block(port)
                                if (block != null && block.first == 0xE7) {
                                    parseVagTriplets(block.second)
                                } else if (block != null) {
                                    log("KWP1281 гр.%03d: ответ title=0x%02X, data=${block.second.toHex()}".format(g, block.first))
                                    withContext(Dispatchers.Main) {
                                        tvCellValues[0].text = "Н/Д"
                                        tvCellNorms[0].text = "Блок вернул 0x%02X (возможно, группа %03d не поддерживается АКПП)".format(block.first, g)
                                    }
                                } else {
                                    val drain = ByteArray(64)
                                    val nDrain = try { port.read(drain, 20) } catch (_: Exception) { 0 }
                                    val hexDrain = if (nDrain > 0) drain.copyOf(nDrain).toHex() else "пусто"
                                    delay(40)
                                    val retrySent = sendKwp1281Block(port, 0x29, byteArrayOf(g.toByte()), fastMode = true)
                                    val retryBlock = if (retrySent) readKwp1281Block(port, fastMode = true) else null
                                    if (retryBlock != null && retryBlock.first == 0xE7) {
                                        parseVagTriplets(retryBlock.second)
                                    } else {
                                        log("KWP1281 гр.%03d: таймаут после ретрая (rx=$hexDrain)".format(g))
                                        delay(400)
                                    }
                                }
                            }
                        } finally {
                            isBusy.set(false)
                        }
                    }
                    delay(35)
                }
            }
        }
    }

    private suspend fun parseVagTriplets(data: ByteArray) {
        val gNum = etGroup.text.toString().toIntOrNull() ?: -1
        val presetsSource = currentEnginePresets()
        val normsSource = currentEngineNorms()

        val customLabels = presetsSource.firstOrNull { it.first == gNum }?.third
        val customNorms = normsSource[gNum]

        val vals = Array(4) { "---" }
        val lbls = Array(4) { i -> customLabels?.getOrNull(i) ?: "ОКНО ${i + 1}" }
        val norms = Array(4) { i -> customNorms?.getOrNull(i) ?: "Измеряемый параметр блока (канал ${gNum.toString().padStart(3, '0')})" }
        val valColors = Array(4) { "#58A6FF" }

        for (i in 0 until 4) {
            val off = i * 3
            if (off + 2 < data.size) {
                val f = data[off].toInt() and 0xFF
                val a = data[off + 1].toInt() and 0xFF
                val b = data[off + 2].toInt() and 0xFF
                val decoded = decodeVagFormula(f, a, b)
                vals[i] = decoded.first
                if (customLabels == null) lbls[i] = decoded.second
                val (tag, colorHex) = evaluateParameterNorm(gNum, i, decoded.first, f, a, b)
                valColors[i] = colorHex
                if (tag != null) {
                    norms[i] = "[$tag] ${norms[i]}"
                }
            }
        }

        withContext(Dispatchers.Main) {
            for (i in 0..3) {
                tvCellValues[i].text = vals[i]
                tvCellValues[i].setTextColor(Color.parseColor(valColors[i]))
                tvCellLabels[i].text = lbls[i]
                tvCellNorms[i].text = norms[i]
                tvCellNorms[i].setTextColor(
                    Color.parseColor(if (valColors[i] == "#58A6FF") "#8B949E" else valColors[i])
                )
            }
        }
    }

    private fun decodeVagFormula(f: Int, a: Int, b: Int): Pair<String, String> {
        return when (f) {
            0x01 -> Pair(String.format(Locale.US, "%.0f RPM", a * b * 0.2), "ОБОРОТЫ")
            0x02 -> Pair(String.format(Locale.US, "%.1f %%", a * b * 0.002), "НАГРУЗКА")
            0x03 -> Pair(String.format(Locale.US, "%.1f °", a * b * 0.002), "УГОЛ / ДРОССЕЛЬ")
            0x04 -> Pair(String.format(Locale.US, "%.1f ATDC", (b - 127) * a * 0.01), "УОЗ")
            0x05 -> Pair(String.format(Locale.US, "%.1f °C", a * (b - 100) * 0.1), "ТЕМПЕРАТУРА")
            0x06 -> Pair(String.format(Locale.US, "%.2f V", a * b * 0.001), "НАПРЯЖЕНИЕ")
            0x07 -> Pair(String.format(Locale.US, "%.0f км/ч", a * b * 0.01), "СКОРОСТЬ")
            0x08 -> Pair(String.format(Locale.US, "%.1f", a * b * 0.1), "ЗНАЧЕНИЕ")
            0x09 -> Pair(String.format(Locale.US, "%.1f °", (b - 127) * a * 0.02), "УГОЛ")
            0x0B -> Pair(String.format(Locale.US, "%.3f", a * (b - 128) * 0.0001 + 1.0), "ЛЯМБДА")
            0x0E -> Pair(String.format(Locale.US, "%.2f бар", a * b * 0.005), "ДАВЛЕНИЕ")
            0x0F -> Pair(String.format(Locale.US, "%.2f мс", a * b * 0.01), "ВРЕМЯ ВПРЫСКА")
            0x10 -> Pair(b.toString(2).padStart(8, '0'), "БИТОВЫЕ ФЛАГИ")
            0x12 -> Pair(String.format(Locale.US, "%.0f мбар", a * b * 0.04), "НАДДУВ")
            0x14 -> Pair(String.format(Locale.US, "%.1f %%", a * (b - 128) * 0.01), "КОРРЕКЦИЯ")
            0x15 -> Pair(String.format(Locale.US, "%.2f V", a * b * 0.001), "НАПРЯЖЕНИЕ")
            0x16 -> Pair(String.format(Locale.US, "%.2f мс", a * b * 0.001), "ВРЕМЯ")
            0x17 -> Pair(String.format(Locale.US, "%.1f %%", a * b * 0.0039), "СКВАЖНОСТЬ")
            0x19 -> Pair(String.format(Locale.US, "%.2f г/с", (b * 1.421) + (a / 182.0)), "РАСХОД ВОЗДУХА")
            0x1B -> Pair(String.format(Locale.US, "%.1f BTDC", (b - 128) * a * 0.01), "УОЗ")
            0x21 -> Pair(String.format(Locale.US, "%.1f %%", if (a == 0) b * 1.0 else (b * 100.0) / a), "ПРОЦЕНТ")
            0x25 -> Pair("Код: $b", "СОСТОЯНИЕ")
            0x36 -> Pair(((a shl 8) or b).toString(), "СЧЁТЧИК")
            else -> Pair("$a / $b", "ФОРМУЛА %02X".format(f))
        }
    }

    private fun openFullScreenBoost() {
        if (!isConnectedToEcu) {
            Toast.makeText(this, "Сначала подключитесь к двигателю", Toast.LENGTH_SHORT).show()
            return
        }
        pollingJob?.cancel()
        fastBoostJob?.cancel()
        btnPollToggle.text = "СТАРТ ОПРОСА"

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        maxBoostBar = -1.0
        maxRpm = 0.0
        smoothedActMbar = null
        tvBoostPeakBar.text = "ПИК НАДДУВА: 0.00 BAR"
        tvBoostPeakRpm.text = "ПИК ОБОРОТОВ: 0 RPM"
        boostOverlay.visibility = View.VISIBLE

        fastBoostJob = scope.launch(Dispatchers.IO) {
            val reqKwp2000 = byteArrayOf(0x21, 0x73)
            val reqKwp1281 = byteArrayOf(0x73)
            while (isActive && isConnectedToEcu) {
                if (activeProtocol == "KWP2000") {
                    val resp = sendKwp2000Payload(reqKwp2000, fastMode = false)
                    val idx = findGroup115PayloadIndex(resp)
                    if (idx != -1 && resp.size >= idx + 14) {
                        updateBoostUiFromGroup115(resp.sliceArray((idx + 2) until (idx + 14)))
                    }
                    delay(12)
                } else if (activeProtocol == "KWP1281") {
                    val port = usbPort ?: break
                    if (isBusy.compareAndSet(false, true)) {
                        try {
                            sendKwp1281Block(port, 0x29, reqKwp1281, fastMode = false)
                            val block = readKwp1281Block(port, fastMode = false)
                            if (block != null && block.first == 0xE7 && block.second.size >= 12) {
                                updateBoostUiFromGroup115(block.second)
                            }
                        } finally {
                            isBusy.set(false)
                        }
                    }
                    delay(20)
                } else {
                    delay(25)
                }
            }
        }
    }

    private fun closeFullScreenBoost() {
        fastBoostJob?.cancel()
        boostOverlay.visibility = View.GONE
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private var lastBoostColorHex = ""
    private var smoothedActMbar: Double? = null

    private fun findGroup115PayloadIndex(resp: ByteArray): Int {
        for (i in 0..(resp.size - 14)) {
            if ((resp[i].toInt() and 0xFF) == 0x61 && (resp[i + 1].toInt() and 0xFF) == 0x73) {
                val fRpm = resp[i + 2].toInt() and 0xFF
                val fLoad = resp[i + 5].toInt() and 0xFF
                val fReq = resp[i + 8].toInt() and 0xFF
                val fAct = resp[i + 11].toInt() and 0xFF
                if (fRpm in 0x01..0x40 && fLoad in 0x01..0x40 && fReq in 0x01..0x40 && fAct in 0x01..0x40) {
                    return i
                }
            }
        }
        return -1
    }

    private suspend fun updateBoostUiFromGroup115(data: ByteArray) {
        if (data.size < 12) return
        val rpm = (data.get(1).toInt() and 0xFF) * (data.get(2).toInt() and 0xFF) * 0.2
        val reqMbar = (data.get(7).toInt() and 0xFF) * (data.get(8).toInt() and 0xFF) * 0.04
        val rawActMbar = (data.get(10).toInt() and 0xFF) * (data.get(11).toInt() and 0xFF) * 0.04

        if (rpm !in 0.0..9500.0 || rawActMbar !in 150.0..4500.0) return

        val actMbar = smoothedActMbar?.let { prev ->
            if (Math.abs(rawActMbar - prev) > 900.0) prev else prev * 0.35 + rawActMbar * 0.65
        } ?: rawActMbar
        smoothedActMbar = actMbar

        val relBar = (actMbar - 1000.0) / 1000.0
        var peakChanged = false
        if (relBar > maxBoostBar) {
            maxBoostBar = relBar
            peakChanged = true
        }
        if (rpm > maxRpm) {
            maxRpm = rpm
            peakChanged = true
        }

        val prog = ((relBar + 0.7) * 100.0).toInt().coerceIn(0, 200)
        val sign = if (relBar >= 0.0) "+" else ""
        val colorHex = when {
            relBar >= 0.85 -> "#FF7B72"
            relBar >= 0.10 -> "#3FB950"
            else -> "#58A6FF"
        }

        val bigText = String.format(Locale.US, "%s%.2f BAR", sign, relBar)
        val peakBarText = if (peakChanged) {
            val peakSign = if (maxBoostBar >= 0.0) "+" else ""
            String.format(Locale.US, "ПИК НАДДУВА: %s%.2f BAR", peakSign, maxBoostBar)
        } else null
        val peakRpmText = if (peakChanged) {
            String.format(Locale.US, "ПИК ОБОРОТОВ: %.0f RPM", maxRpm)
        } else null
        val reqActText = String.format(Locale.US, "Запрос (3): %.0f мбар   |   Факт (4): %.0f мбар", reqMbar, actMbar)
        val rpmText = String.format(Locale.US, "Обороты: %.0f RPM", rpm)

        withContext(Dispatchers.Main) {
            tvBoostBigBar.text = bigText
            if (colorHex != lastBoostColorHex) {
                lastBoostColorHex = colorHex
                tvBoostBigBar.setTextColor(Color.parseColor(colorHex))
            }
            pbBoostBar.progress = prog
            if (peakBarText != null) tvBoostPeakBar.text = peakBarText
            if (peakRpmText != null) tvBoostPeakRpm.text = peakRpmText
            tvBoostReqAct.text = reqActText
            tvBoostRpm.text = rpmText
        }
    }

    private fun confirmThrottleAdaptation() {
        if (!isConnectedToEcu) {
            Toast.makeText(this, "Сначала подключитесь к двигателю", Toast.LENGTH_SHORT).show()
            return
        }
        val isAebKwp1281 = (activeProtocol == "KWP1281" && selectedEngineProfile == "AEB")
        val channelText = if (isAebKwp1281) "Канал 098 (AEB / KWP1281)" else "Канал 060 (AWM / KWP2000)"

        AlertDialog.Builder(this)
            .setTitle("Адаптация ДЗ ($channelText)")
            .setMessage("Проверьте условия перед запуском:\n• Зажигание ВКЛ, двигатель ЗАГЛУШЕН\n• Педаль газа не нажата\n• Ошибки в ЭБУ предварительно стёрты\n\nЗапустить адаптацию ($channelText)?")
            .setPositiveButton("Запустить") { _, _ ->
                if (isAebKwp1281) runThrottleAdaptation098Kwp1281() else runThrottleAdaptation060()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun runThrottleAdaptation060() {
        pollingJob?.cancel()
        etGroup.setText("060")
        btnPollToggle.text = "СТОП ОПРОСА"
        log("Запуск адаптации ДЗ (группа 060)...")

        pollingJob = scope.launch(Dispatchers.IO) {
            val startResp = sendKwp2000Payload(byteArrayOf(0x31, 0x60, 0x00))
            log("TBA 060 Start RX: ${startResp.toHex()}")

            for (step in 1..35) {
                if (!isActive || !isConnectedToEcu) break
                val resp = sendKwp2000Payload(byteArrayOf(0x21, 0x60))
                val idx = resp.indexOf(0x61.toByte())
                if (idx != -1 && resp.size > idx + 2) {
                    val data = resp.sliceArray((idx + 2) until resp.size)
                    parseVagTriplets(data)

                    if (data.size >= 12) {
                        val statusVal = data.get(11).toInt() and 0xFF
                        val statusText = when (statusVal) {
                            0 -> "ADP RUN..."
                            1 -> "ADP OK ✓"
                            2 -> "ADP ERROR!"
                            else -> "СТАТУС: $statusVal"
                        }
                        withContext(Dispatchers.Main) {
                            tvCellValues.get(3).text = statusText
                            tvCellLabels.get(3).text = "СТАТУС АДАПТАЦИИ"
                        }
                        if (statusVal == 1 || statusVal == 2) {
                            log("Адаптация ДЗ завершена: $statusText")
                            break
                        }
                    }
                }
                delay(300)
            }

            sendKwp2000Payload(byteArrayOf(0x32, 0x60))
            withContext(Dispatchers.Main) {
                btnPollToggle.text = "СТАРТ ОПРОСА"
            }
        }
    }

    private fun runThrottleAdaptation098Kwp1281() {
        val port = usbPort
        if (port == null || !isConnectedToEcu || activeProtocol != "KWP1281") {
            Toast.makeText(this, "Подключитесь к ЭБУ AEB по USB KKL (KWP1281)", Toast.LENGTH_SHORT).show()
            return
        }
        pollingJob?.cancel()
        etGroup.setText("098")
        btnPollToggle.text = "СТОП ОПРОСА"
        log("Запуск адаптации ДЗ AEB (канал 098, KWP1281)...")

        pollingJob = scope.launch(Dispatchers.IO) {
            while (!isBusy.compareAndSet(false, true)) delay(10)
            try {
                sendKwp1281Block(port, 0x28, byteArrayOf(0x62))
                readKwp1281Block(port)
            } finally {
                isBusy.set(false)
            }

            for (step in 1..25) {
                if (!isActive || !isConnectedToEcu) break
                while (!isBusy.compareAndSet(false, true)) delay(10)
                try {
                    sendKwp1281Block(port, 0x29, byteArrayOf(0x62))
                    val block = readKwp1281Block(port)
                    if (block != null && block.first == 0xE7) {
                        parseVagTriplets(block.second)
                    }
                } finally {
                    isBusy.set(false)
                }
                delay(350)
            }

            withContext(Dispatchers.Main) {
                btnPollToggle.text = "СТАРТ ОПРОСА"
                log("Цикл адаптации 098 завершён.")
            }
        }
    }

    private fun showAwmGroupsDialog() {
        val isTcu = (spinnerModule.selectedItemPosition == 1)
        val presetsSource = currentEnginePresets()
        val normsSource = currentEngineNorms()
        val dialogTitle = if (isTcu) {
            "Измеряемые группы АКПП (ZF 5HP19)"
        } else {
            "Измеряемые группы ДВС (1.8T AEB / AWM)"
        }

        val titles = presetsSource.map { it.second }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(dialogTitle)
            .setItems(titles) { _, which ->
                val selected = presetsSource[which]
                etGroup.setText(selected.first.toString().padStart(3, '0'))
                for (i in 0..3) {
                    tvCellLabels[i].text = selected.third[i]
                    tvCellValues[i].text = "---"
                    tvCellNorms[i].text = normsSource[selected.first]?.getOrNull(i) ?: ""
                }
                if (isConnectedToEcu) {
                    pollingJob?.cancel()
                    toggleGroupPolling()
                }
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun openOutputTestDialog() {
        if (!isConnectedToEcu) {
            Toast.makeText(this, "Сначала подключитесь к ЭБУ", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Тест исполнителей (Output Tests)")
            .setMessage("Внимание! Двигатель должен быть ЗАГЛУШЕН, зажигание ВКЛЮЧЕНО.\n\nНажимайте «Активировать / Далее» для поочерёдной проверки клапанов, форсунок и реле.")
            .setPositiveButton("Начать тест") { _, _ ->
                outputTestStepIndex = 0
                showActiveOutputTestWindow()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showActiveOutputTestWindow() {
        val tvStepInfo = TextView(this).apply {
            text = "Нажмите «Активировать / Далее» для запуска первого элемента"
            textSize = 15f
            setPadding(48, 32, 48, 16)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Тест исполнителей")
            .setView(tvStepInfo)
            .setPositiveButton("Активировать / Далее", null)
            .setNegativeButton("Завершить") { _, _ ->
                stopOutputTests()
            }
            .setCancelable(false)
            .create()

        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            triggerNextOutputTestStep(tvStepInfo)
        }
    }

    private fun triggerNextOutputTestStep(tvInfo: TextView) {
        pollingJob?.cancel()
        btnPollToggle.text = "СТАРТ ОПРОСА"
        val stepName = awmOutputSteps.getOrElse(outputTestStepIndex) { "Шаг ${outputTestStepIndex + 1}: Следующий элемент" }
        outputTestStepIndex++

        scope.launch(Dispatchers.IO) {
            if (activeProtocol == "KWP2000") {
                val resp = sendKwp2000Payload(byteArrayOf(0x30, 0x00, 0x07))
                log("OutputTest ($stepName) RX: ${resp.toHex()}")
                withContext(Dispatchers.Main) {
                    if (resp.contains(0x7F.toByte()) && resp.contains(0x22.toByte())) {
                        tvInfo.text = "Отказ ЭБУ (0x22): Заглушите двигатель и включите зажигание!"
                    } else if (resp.contains(0x70.toByte())) {
                        tvInfo.text = "АКТИВНО:\n$stepName\n\nПрислушайтесь к щелчкам клапана/реле под капотом."
                    } else {
                        tvInfo.text = "Выполнено: $stepName\nОтвет ЭБУ: ${resp.toHex()}"
                    }
                }
            } else if (activeProtocol == "KWP1281") {
                val port = usbPort ?: return@launch
                while (!isBusy.compareAndSet(false, true)) delay(10)
                try {
                    sendKwp1281Block(port, 0x04, byteArrayOf(0x00))
                    val block = readKwp1281Block(port)
                    val idByte = block?.second?.firstOrNull()?.toInt()?.and(0xFF) ?: -1
                    log("KWP1281 OutputTest RX title=${block?.first} id=$idByte")
                    withContext(Dispatchers.Main) {
                        tvInfo.text = if (block?.first == 0xF5) {
                            "АКТИВНО (KWP1281, код $idByte):\n$stepName"
                        } else {
                            "Тесты исполнителей в этом блоке завершены."
                        }
                    }
                } finally {
                    isBusy.set(false)
                }
            }
        }
    }

    private fun stopOutputTests() {
        scope.launch(Dispatchers.IO) {
            if (activeProtocol == "KWP2000") {
                sendKwp2000Payload(byteArrayOf(0x30, 0x00, 0x00))
            }
            log("Тест исполнителей завершён.")
        }
    }

    private fun dpToPx(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun makeBoxBg(fillHex: String, strokeHex: String, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(dpToPx(1), Color.parseColor(strokeHex))
            cornerRadius = radiusDp * resources.displayMetrics.density
        }
    }

    private fun refreshLoggerQueueUi() {
        loggerQueueContainer.removeAllViews()
        val presetsSource = currentEnginePresets()

        if (selectedLogGroups.isEmpty()) {
            val emptyTxt = TextView(this).apply {
                text = "Список пуст. Нажмите «+ ДОБАВИТЬ ГРУППУ»."
                textSize = 13f
                setTextColor(Color.parseColor("#8B949E"))
                setPadding(dpToPx(8), dpToPx(12), dpToPx(8), dpToPx(12))
            }
            loggerQueueContainer.addView(emptyTxt)
            return
        }

        selectedLogGroups.forEachIndexed { index, grpNum ->
            val presetTitle = presetsSource.firstOrNull { it.first == grpNum }?.second
                ?: "Группа ${grpNum.toString().padStart(3, '0')}"

            val rowCard = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = makeBoxBg("#161B22", "#30363D", 10f)
                setPadding(dpToPx(10), dpToPx(6), dpToPx(8), dpToPx(6))
            }

            val tvTitle = TextView(this).apply {
                text = "${index + 1}. $presetTitle"
                textSize = 12f
                setTextColor(Color.parseColor("#E6EDF3"))
            }

            val btnUp = Button(this).apply {
                text = "↑"
                textSize = 13f
                setTextColor(Color.WHITE)
                background = makeBoxBg("#21262D", "#484F58", 8f)
                setOnClickListener {
                    if (!isMultiLogging && index > 0) {
                        val item = selectedLogGroups.removeAt(index)
                        selectedLogGroups.add(index - 1, item)
                        saveLogGroupsPrefs()
                        refreshLoggerQueueUi()
                    }
                }
            }

            val btnDown = Button(this).apply {
                text = "↓"
                textSize = 13f
                setTextColor(Color.WHITE)
                background = makeBoxBg("#21262D", "#484F58", 8f)
                setOnClickListener {
                    if (!isMultiLogging && index < selectedLogGroups.size - 1) {
                        val item = selectedLogGroups.removeAt(index)
                        selectedLogGroups.add(index + 1, item)
                        saveLogGroupsPrefs()
                        refreshLoggerQueueUi()
                    }
                }
            }

            val btnDel = Button(this).apply {
                text = "✕"
                textSize = 12f
                setTextColor(Color.parseColor("#FF7B72"))
                background = makeBoxBg("#21262D", "#DA3633", 8f)
                setOnClickListener {
                    if (!isMultiLogging) {
                        selectedLogGroups.removeAt(index)
                        saveLogGroupsPrefs()
                        refreshLoggerQueueUi()
                    }
                }
            }

            rowCard.addView(tvTitle, LinearLayout.LayoutParams(0, -2, 1f))
            rowCard.addView(btnUp, LinearLayout.LayoutParams(dpToPx(36), dpToPx(34)).apply { rightMargin = dpToPx(4) })
            rowCard.addView(btnDown, LinearLayout.LayoutParams(dpToPx(36), dpToPx(34)).apply { rightMargin = dpToPx(4) })
            rowCard.addView(btnDel, LinearLayout.LayoutParams(dpToPx(36), dpToPx(34)))

            loggerQueueContainer.addView(rowCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpToPx(6) })
        }
    }

    private fun showAddLogGroupDialog() {
        if (isMultiLogging) return
        val presetsSource = currentEnginePresets()

        val items = mutableListOf(
            "★ ВЫБРАТЬ ВСЕ ГРУППЫ ИЗ СПИСКА (${presetsSource.size} шт.)",
            "✎ Ввести любой номер группы вручную (000–255)"
        )
        items.addAll(presetsSource.map { it.second })

        AlertDialog.Builder(this)
            .setTitle("Добавить группу в лог")
            .setItems(items.toTypedArray()) { _, which ->
                when (which) {
                    0 -> {
                        for (p in presetsSource) {
                            if (!selectedLogGroups.contains(p.first)) selectedLogGroups.add(p.first)
                        }
                        saveLogGroupsPrefs()
                        refreshLoggerQueueUi()
                    }
                    1 -> {
                        val input = EditText(this).apply {
                            inputType = InputType.TYPE_CLASS_NUMBER
                            hint = "Например: 004 или 098"
                        }
                        AlertDialog.Builder(this)
                            .setTitle("Номер группы (0–255)")
                            .setView(input)
                            .setPositiveButton("Добавить") { _, _ ->
                                val num = input.text.toString().toIntOrNull()
                                if (num != null && num in 0..255) {
                                    if (!selectedLogGroups.contains(num)) {
                                        selectedLogGroups.add(num)
                                        saveLogGroupsPrefs()
                                    }
                                    refreshLoggerQueueUi()
                                }
                            }
                            .setNegativeButton("Отмена", null)
                            .show()
                    }
                    else -> {
                        val chosen = presetsSource[which - 2].first
                        if (!selectedLogGroups.contains(chosen)) {
                            selectedLogGroups.add(chosen)
                            saveLogGroupsPrefs()
                            refreshLoggerQueueUi()
                        } else {
                            Toast.makeText(this, "Группа уже в списке", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun startMultiGroupLogging() {
        if (!isConnectedToEcu) {
            Toast.makeText(this, "Сначала подключитесь к ЭБУ", Toast.LENGTH_SHORT).show()
            return
        }
        if (selectedLogGroups.isEmpty()) {
            Toast.makeText(this, "Добавьте хотя бы одну группу для записи", Toast.LENGTH_SHORT).show()
            return
        }

        pollingJob?.cancel()
        btnPollToggle.text = "СТАРТ ОПРОСА"
        isMultiLogging = true
        multiCsvRows.clear()

        val presetsSource = currentEnginePresets()

        val headerCols = mutableListOf("Время (сек)")
        for (g in selectedLogGroups) {
            val gStr = g.toString().padStart(3, '0')
            val lbls = presetsSource.firstOrNull { it.first == g }?.third
                ?: listOf("Окно 1", "Окно 2", "Окно 3", "Окно 4")
            for (w in 0..3) {
                headerCols.add("[$gStr] ${lbls[w]}")
            }
        }
        multiCsvRows.add(headerCols.joinToString(";"))

        btnMultiLogToggle.text = "СТОП И СОХРАНИТЬ (0 строк)"
        btnMultiLogToggle.background = makeBoxBg("#B62324", "#FF7B72", 12f)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val groupsSnapshot = selectedLogGroups.toList()
        val tStart = System.currentTimeMillis()

        multiLogJob = scope.launch(Dispatchers.IO) {
            while (isActive && isMultiLogging && isConnectedToEcu) {
                val sec = String.format(Locale.US, "%.2f", (System.currentTimeMillis() - tStart) / 1000.0)
                val rowCols = mutableListOf(sec)
                val previewLines = StringBuilder("Время: ${sec}с | Строк: ${multiCsvRows.size}\n")

                for (g in groupsSnapshot) {
                    if (!isMultiLogging) break
                    val vals = readSingleGroupValues(g)
                    rowCols.addAll(vals)
                    previewLines.appendLine("Гр.${g.toString().padStart(3, '0')}: ${vals[0]} | ${vals[1]} | ${vals[2]} | ${vals[3]}")
                }

                if (isMultiLogging) {
                    multiCsvRows.add(rowCols.joinToString(";"))
                    val count = multiCsvRows.size - 1
                    withContext(Dispatchers.Main) {
                        btnMultiLogToggle.text = "СТОП И СОХРАНИТЬ ($count строк)"
                        tvLoggerLivePreview.text = previewLines.toString()
                    }
                }
                delay(40)
            }
        }
    }

    private suspend fun readSingleGroupValues(grp: Int): List<String> {
        var rawTriplets = byteArrayOf()
        if (activeProtocol == "KWP2000") {
            val resp = sendKwp2000Payload(byteArrayOf(0x21, grp.toByte()))
            val idx61 = resp.indexOf(0x61.toByte())
            if (idx61 != -1 && resp.size > idx61 + 2) {
                rawTriplets = resp.sliceArray((idx61 + 2) until resp.size)
            }
        } else if (activeProtocol == "KWP1281") {
            val port = usbPort
            if (port != null) {
                while (!isBusy.compareAndSet(false, true)) delay(10)
                try {
                    sendKwp1281Block(port, 0x29, byteArrayOf(grp.toByte()))
                    val block = readKwp1281Block(port)
                    if (block?.first == 0xE7) rawTriplets = block.second
                } finally {
                    isBusy.set(false)
                }
            }
        }

        val res = mutableListOf("---", "---", "---", "---")
        for (i in 0 until 4) {
            val off = i * 3
            if (off + 2 < rawTriplets.size) {
                val f = rawTriplets[off].toInt() and 0xFF
                val a = rawTriplets[off + 1].toInt() and 0xFF
                val b = rawTriplets[off + 2].toInt() and 0xFF
                res[i] = decodeVagFormula(f, a, b).first
            }
        }
        return res
    }

    private fun stopAndSaveMultiLog() {
        isMultiLogging = false
        multiLogJob?.cancel()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        btnMultiLogToggle.text = "НАЧАТЬ ЗАПИСЬ В ДОКУМЕНТЫ"
        btnMultiLogToggle.background = makeBoxBg("#238636", "#2EA043", 12f)

        if (multiCsvRows.size <= 1) {
            Toast.makeText(this, "Нет записанных строк", Toast.LENGTH_SHORT).show()
            return
        }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val grpTag = selectedLogGroups.take(4).joinToString("-") { it.toString().padStart(3, '0') }
        val fileName = "VAG_LOG_${grpTag}_$stamp.csv"

        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val contentBytes = bom + multiCsvRows.joinToString("\r\n").toByteArray(Charsets.UTF_8)

        try {
            var savedLocation = "Документы/VAG_Logs/$fileName"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/VAG_Logs")
                }
                val uri = contentResolver.insert(MediaStore.Files.getContentUri("external"), values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { it.write(contentBytes) }
                }
            } else {
                val docsDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "VAG_Logs")
                docsDir.mkdirs()
                val file = File(docsDir, fileName)
                file.writeBytes(contentBytes)
                savedLocation = file.absolutePath
            }

            val totalRows = multiCsvRows.size - 1
            log("Мульти-лог сохранён: $savedLocation ($totalRows строк)")

            AlertDialog.Builder(this)
                .setTitle("Лог сохранён в Документы!")
                .setMessage("Путь: $savedLocation\nЗаписано строк: $totalRows\nГрупп в каждом ряду: ${selectedLogGroups.size}")
                .setPositiveButton("Отправить в мессенджер") { _, _ ->
                    val shareText = multiCsvRows.take(150).joinToString("\n")
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, fileName)
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    startActivity(Intent.createChooser(sendIntent, "Поделиться CSV-логом"))
                }
                .setNegativeButton("Закрыть", null)
                .show()
        } catch (e: Exception) {
            log("Ошибка записи в Документы: ${e.message}")
            Toast.makeText(this, "Ошибка сохранения: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stripEcho(sent: ByteArray, received: ByteArray): ByteArray {
        if (received.size <= sent.size) return byteArrayOf()
        for (i in sent.indices) if (sent[i] != received[i]) return received
        return received.sliceArray(sent.size until received.size)
    }

    private fun extractPrintableAscii(bytes: ByteArray): String {
        val sb = StringBuilder()
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 32..126) sb.append(c.toChar())
        }
        return sb.toString().trim()
    }

    private fun log(msg: String) {
        scope.launch(Dispatchers.Main) { tvOutput.append("$msg\n") }
    }

    private fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            requestBluetoothElmConnection()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        pollingJob?.cancel()
        keepAliveJob?.cancel()
        try { usbPort?.close() } catch (_: Exception) {}
        try { btSocket?.close() } catch (_: Exception) {}
        try { unregisterReceiver(usbReceiver) } catch (_: Exception) {}
    }
}
