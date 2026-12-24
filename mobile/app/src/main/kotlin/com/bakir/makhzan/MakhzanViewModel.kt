package com.bakir.makhzan

import android.app.Application
import com.bakir.makhzan.core.cloud.CloudConfig
import com.bakir.makhzan.core.cloud.CloudErrorKind
import com.bakir.makhzan.core.cloud.CloudException
import com.bakir.makhzan.core.cloud.CloudUser
import com.bakir.makhzan.core.cloud.FileSyncStateStore
import com.bakir.makhzan.core.cloud.ICloud
import com.bakir.makhzan.core.cloud.ICloudAuth
import com.bakir.makhzan.core.cloud.MeInfo
import com.bakir.makhzan.core.cloud.Perm
import com.bakir.makhzan.core.cloud.PermissionCatalog
import com.bakir.makhzan.core.cloud.ReminderSettings
import com.bakir.makhzan.core.cloud.ShopPatch
import com.bakir.makhzan.core.cloud.SupabaseCloud
import com.bakir.makhzan.core.cloud.RawWebSocket
import com.bakir.makhzan.core.cloud.RealtimeClient
import com.bakir.makhzan.core.cloud.SyncEngine
import com.bakir.makhzan.core.cloud.SyncOptions
import com.bakir.makhzan.core.cloud.UrlConnectionTransport
import com.bakir.makhzan.core.model.Booking
import com.bakir.makhzan.core.model.BookingRules
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.OutboundMessage
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.Transaction
import com.bakir.makhzan.core.model.Truck
import com.bakir.makhzan.core.storage.DataCorruptedException
import com.bakir.makhzan.core.storage.FileDatabaseStore
import com.bakir.makhzan.presentation.AppModel
import com.bakir.makhzan.presentation.AppState
import com.bakir.makhzan.presentation.IntakeLine
import com.bakir.makhzan.presentation.TruckIntake
import com.bakir.makhzan.presentation.ChangeNotifier
import com.bakir.makhzan.presentation.ComposedMessage
import com.bakir.makhzan.presentation.IncomingChanges
import com.bakir.makhzan.presentation.CustomerForm
import com.bakir.makhzan.presentation.CustomerFormLogic
import com.bakir.makhzan.presentation.CustomerFormResult
import com.bakir.makhzan.presentation.DeleteCheck
import com.bakir.makhzan.presentation.DeleteRules
import com.bakir.makhzan.presentation.Display
import com.bakir.makhzan.presentation.Messaging
import com.bakir.makhzan.presentation.PaymentForm
import com.bakir.makhzan.presentation.PaymentFormLogic
import com.bakir.makhzan.presentation.PaymentFormResult
import com.bakir.makhzan.presentation.ProductForm
import com.bakir.makhzan.presentation.ProductFormLogic
import com.bakir.makhzan.presentation.ProductFormResult
import com.bakir.makhzan.presentation.Reminders
import com.bakir.makhzan.presentation.SyncCoordinator
import com.bakir.makhzan.presentation.SyncUi
import com.bakir.makhzan.presentation.SystemClock
import com.bakir.makhzan.presentation.TransactionForm
import com.bakir.makhzan.presentation.TransactionFormLogic
import com.bakir.makhzan.presentation.TransactionFormResult
import com.bakir.makhzan.presentation.TruckForm
import com.bakir.makhzan.presentation.TruckFormLogic
import com.bakir.makhzan.presentation.TruckFormResult
import com.bakir.makhzan.presentation.NoticeTarget
import com.bakir.makhzan.presentation.RefreshController
import com.bakir.makhzan.presentation.SoundCue
import com.bakir.makhzan.presentation.RefreshResult
import com.bakir.makhzan.presentation.UpdateController
import com.bakir.makhzan.presentation.UserForm
import com.bakir.makhzan.presentation.UserFormLogic
import com.bakir.makhzan.presentation.UserFormResult
import com.bakir.makhzan.presentation.UserItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** رسالة عابرة تُعرض كـ Snackbar. */
data class UiMessage(val text: String, val isError: Boolean = false, val cue: SoundCue? = null)

/** مراحل الإقلاع: تحميل البيانات من الملف. */
sealed interface Boot {
    data object Loading : Boot
    data object Ready : Boot
    data class Failed(val path: String) : Boot
}

data class UsersUi(val items: List<UserItem> = emptyList(), val loading: Boolean = false, val error: String? = null, val loaded: Boolean = false)

/** Local demo. This process never creates an authentication session. */
class MakhzanViewModel(private val application: Application) {
    /** نطاق التطبيق (لا الشاشة): تستمر المزامنة والإشعارات حتى لو أُغلقت الواجهة. */
    private val errorHandler = kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        android.util.Log.e("Makhzan", "Unexpected background error", e)
        notify("تعذّرت العملية، حاول مجدداً", isError = true)
    }
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate + errorHandler)

    /**
     * نطاق المزامنة على مجرى الإدخال/الإخراج لا الرئيسي: الدمج وحساب المخزن وحفظ الملف (تسلسل JSON + fsync) بعد كل رفع أو سحب
     * كانت تجري على الخيط الرئيسي فتتقطّع الواجهة. المحرّك نفسه يُسلسل دوراته (قفل) فلا تداخل.
     */
    private val syncScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO + errorHandler)

    private val _boot = MutableStateFlow<Boot>(Boot.Loading)
    val boot: StateFlow<Boot> = _boot.asStateFlow()

    private val _state = MutableStateFlow<AppState?>(null)
    val state: StateFlow<AppState?> = _state.asStateFlow()

    private val _sync = MutableStateFlow(SyncUi())
    val sync: StateFlow<SyncUi> = _sync.asStateFlow()

    private val _users = MutableStateFlow(UsersUi())
    val users: StateFlow<UsersUi> = _users.asStateFlow()

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 16)
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    private val dir = application.filesDir
    private val cloud = com.bakir.makhzan.core.cloud.Showcase()
    private val teamOutbox = TeamOutbox(application)
    @Volatile private var model: AppModel? = null
    val refresh = RefreshController(scope) {
        refreshActivity()
        RefreshResult.Updated(0)
    }
    private var catalog: PermissionCatalog? = null
    val dataPath: String get() = "${dir.path}/data.json"
    val today get() = model?.clock?.today() ?: java.time.LocalDate.now()
    val currentVersion: String get() = BuildConfig.VERSION_NAME

    // يقرأ من النموذج مباشرة (لا من نسخة الواجهة المتأخرة) كي تعكس الوصولات آخر حفظ
    private val messaging = Messaging({ model?.state?.value ?: AppState.of(Database.empty()) }) { UUID.randomUUID().toString() }

    val deviceCode: String get() = model?.syncState?.deviceCode?.ifEmpty { null } ?: "-"

    private val journal by lazy {
        com.bakir.makhzan.presentation.ActivityFeed(java.io.File(dir, "activity-v1.json"),
            { com.bakir.makhzan.presentation.activityScope(model?.me) },
            { before -> cloud.activityFeed(before) })
    }
    val activityPage get() = journal.page
    suspend fun refreshActivity(older: Boolean = false) = withContext(Dispatchers.IO) { journal.refresh(older) }

    init {
        syncScope.launch {
            val prefs=application.getSharedPreferences("booking_reminders",android.content.Context.MODE_PRIVATE)
            while(true){
                val m=model;val uid=m?.me?.userId;val now=java.time.Instant.now()
                if(m!=null&&uid!=null&&m.state.value.access.canViewBookings){
                    for(b in m.db.bookings.filter{it.status=="confirmed"}){val arrival=b.arrival?:continue
                        for(n in b.reminders){
                            val due=arrival.minusSeconds(n*60L)
                            val key="$uid:${b.id}:${b.updatedAt}:$n"
                            if(!prefs.getBoolean(key,false)&&!due.isAfter(now)&&due.isAfter(now.minusSeconds(86400))&&due.toEpochMilli()>=b.updatedAt-60000){
                                val title=if(n==0)"حان موعد وصول الحجز" else "تذكير بالحجز"
                                if(AndroidNotifier.booking(application,title,"${b.name} · ${b.date} ${b.time} · ${b.location}","booking:${b.id}",key.hashCode()))prefs.edit().putBoolean(key,true).apply()
                            }
                        }
                    }
                }
                kotlinx.coroutines.delay(5000)
            }
        }
        scope.launch(Dispatchers.IO) {
            try {
                val m = AppModel.load(cloud.open(FileDatabaseStore(dir)), SystemClock(), cloud)
                model = m
                // المشتقات الثقيلة (حسابات الزبائن وتقارير التريلات) تُحسب هنا في الخلفية قبل أول رسم لا أثناءه
                _state.value = m.state.value.warmed()
                syncScope.launch { journal.refresh() }
                _boot.value = Boot.Ready
                // كل حالة جديدة تُسخَّن في الخلفية ثم تُنشر؛ collectLatest يُسقط الوسيطة عند توالي التعديلات
                m.state.collectLatest { s -> _state.value = withContext(Dispatchers.Default) { s.warmed() } }
            } catch (e: DataCorruptedException) {
                _boot.value = Boot.Failed(e.path)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                android.util.Log.e("Makhzan", "Startup", e)
                _boot.value = Boot.Failed(dataPath)
            }
        }
    }

    /** يحسب المشتقات الثقيلة مسبقاً؛ لو تعذّر لأي سبب تُنشر الحالة كما هي (تُحسب عند أول طلب). */
    private fun AppState.warmed(): AppState = try { warm() } catch (e: RuntimeException) { this }

    /** رسالة عابرة مع صوتها: الخطأ يُصدر صوت الخطأ، وغيره [cue] (الافتراضي صوت النجاح). */
    fun notify(text: String, isError: Boolean = false, cue: SoundCue? = null) {
        _messages.tryEmit(UiMessage(text, isError, cue))
    }

    private val _target = MutableStateFlow<NoticeTarget?>(null)

    /** صفحة طُلب فتحها (من نقر إشعار)؛ تستهلكها الواجهة عبر [consumeTarget]. */
    val target: StateFlow<NoticeTarget?> = _target.asStateFlow()

    fun openTarget(key: String?) {
        NoticeTarget.parse(key)?.let { _target.value = it }
    }

    fun consumeTarget() {
        _target.value = null
    }

    /** صوت بلا رسالة (دخول، خروج...). */
    fun cue(cue: SoundCue) {
        _messages.tryEmit(UiMessage("", cue = cue))
    }

    // Old background service classes are not registered in this build.
    fun backgroundPullBlocking(): Boolean = false

    // ------------------------------------------------------------ عام
    private fun commit(change: (Database) -> Database) {
        val m = model ?: return
        scope.launch(Dispatchers.IO) {
            try { m.commit(change)?.let { notify(it, isError = true) } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { android.util.Log.e("Makhzan", "Local commit", e); notify("تعذّر حفظ البيانات", isError = true) }
        }
    }

    /** يحفظ ثم ينفّذ [after] على المجرى الرئيسي (بعد أن صارت الحالة محدَّثة: لعرض وصل برصيد صحيح). */
    private fun commitThen(change: (Database) -> Database, after: () -> Unit) {
        val m = model ?: return
        scope.launch {
            try {
                val err = withContext(Dispatchers.IO) { m.commit(change) }
                if (err != null) notify(err, isError = true) else after()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { android.util.Log.e("Makhzan", "Local commit", e); notify("تعذّر حفظ البيانات", isError = true) }
        }
    }

    private val access get() = _state.value?.access

    /** يتحقق من الصلاحية قبل الفتح (الخادم يفرضها دائماً؛ هنا رسالة مبكرة فقط). */
    fun allow(permission: String, what: String): Boolean {
        if (access?.can(permission) == true) return true
        notify("ليست لديك صلاحية $what", isError = true)
        return false
    }

    private fun newId(): String = UUID.randomUUID().toString()
    fun nextReceiptNo(): String = model?.nextReceiptNo() ?: ""

    // ------------------------------------------------------------ المنتجات
    fun saveProduct(form: ProductForm, editing: Product?): ProductFormResult {
        val m = model ?: return ProductFormResult()
        val r = ProductFormLogic.validate(form, m.db, editing, m.now(), ::newId, showBuyPrice = m.access.canSeeFinance)
        r.product?.let { p ->
            commit { ProductFormLogic.save(it, p) }
            notify(if (editing == null) "تمت إضافة المنتج" else "تم تحديث المنتج", cue = if (editing == null) SoundCue.Add else null)
        }
        return r
    }

    fun checkDeleteProduct(p: Product): DeleteCheck = model?.let { DeleteRules.checkProduct(it.db, p.id) } ?: DeleteCheck()

    fun deleteProduct(p: Product) {
        val m = model ?: return
        commit { DeleteRules.deleteProduct(it, p.id, m.now()) }
        notify("تم حذف المنتج", cue = SoundCue.Delete)
    }

    // ------------------------------------------------------------ الحركات (بيع/شراء/منتجات التريلات)
    /** يُرجع النتيجة، ويُرجع الحركة المحفوظة عبر [onSaved] (لعرض الوصل). */
    fun saveBooking(draft:Booking,onError:(String)->Unit={notify(it,isError=true)},onSaved:(String)->Unit){
        val m=model?:return
        val acc=m.state.value.access
        val old=m.db.bookings.firstOrNull{it.id==draft.id}
        if(if(old==null)!acc.canCreateBookings else !acc.canEditBookings){onError("ليست لديك صلاحية حفظ الحجز");return}
        val fresh=if(draft.customerId==null){
            if(!acc.canCreateCustomers){onError("يلزم إذن إضافة الزبائن");return}
            if(m.db.customers.any{!it.deleted&&(com.bakir.makhzan.core.logic.Phone.normalize(it.phone)==com.bakir.makhzan.core.logic.Phone.normalize(draft.phone)||com.bakir.makhzan.core.logic.Phone.normalize(it.phone2)==com.bakir.makhzan.core.logic.Phone.normalize(draft.phone))}){onError("رقم الهاتف مسجل سابقًا، اختر الزبون الموجود");return}
            Customer(id=newId(),name=draft.name,phone=draft.phone,address=draft.location,category="حجوزات",updatedAt=m.now())
        }else null
        val b=draft.copy(id=draft.id.ifBlank{newId()},customerId=draft.customerId?:fresh?.id,actor=m.me?.fullName.orEmpty(),updatedAt=m.now(),pending=false)
        BookingRules.validate(b)?.let{onError(it);return}
        scope.launch{
            try{
                val e=withContext(Dispatchers.IO){m.commit{db->db.copy(customers=if(fresh==null)db.customers else db.customers+fresh,bookings=db.bookings.filterNot{it.id==b.id}+b)}}
                if(e!=null)onError(e) else{notify("تم حفظ الحجز");onSaved(b.id)}
            }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){onError("تعذر حفظ الحجز")}
        }
    }

    fun setSaleMode(fromTrailers:Boolean) { commit { it.copy(settings=it.settings.copy(sellFromTrailers=fromTrailers)) } }

    fun saveTransaction(form: TransactionForm, editing: Transaction?, onSaved: (Transaction) -> Unit = {}): TransactionFormResult {
        val m = model ?: return TransactionFormResult()
        if (editing == null && form.type == com.bakir.makhzan.core.model.TransactionType.Buy && form.truckId == null) return TransactionFormResult(errors = com.bakir.makhzan.presentation.TransactionFormErrors(product = "سجّل الوارد من التريلات"))
        if (editing == null && form.type == com.bakir.makhzan.core.model.TransactionType.Sell && (form.customerId?.let { m.state.value.customer(it) } == null)) return TransactionFormResult(errors = com.bakir.makhzan.presentation.TransactionFormErrors(product = "اختر الزبون"))
        val effective = if (editing == null && form.type == com.bakir.makhzan.core.model.TransactionType.Sell) form.copy(date = today) else form
        val r = TransactionFormLogic.validate(m.state.value, effective, editing, m.now(), ::newId) { m.nextReceiptNo() }
        r.transaction?.let { tx ->
            commitThen({ TransactionFormLogic.save(it, tx) }) { onSaved(tx) }
            notify(
                when {
                    editing != null -> "تم تحديث الحركة"
                    tx.truckId != null && tx.type == com.bakir.makhzan.core.model.TransactionType.Buy -> "أُضيف المنتج وزاد المخزون"
                    tx.type == com.bakir.makhzan.core.model.TransactionType.Buy -> "تم تسجيل الشراء"
                    else -> "تم تسجيل البيع"
                },
                cue = if (editing == null) SoundCue.Add else null,
            )
        }
        return r
    }

    fun saveSalesBatch(forms: List<TransactionForm>, onSaved: (List<Transaction>) -> Unit): TransactionFormResult {
        val m=model ?: return TransactionFormResult()
        if(forms.isEmpty() || access?.can(Perm.SALES_CREATE)!=true) return TransactionFormResult()
        val saved=mutableListOf<Transaction>()
        var staged=m.db
        for((index,form) in forms.withIndex()) {
            if(form.type!=com.bakir.makhzan.core.model.TransactionType.Sell || form.customerId?.let { m.state.value.customer(it) }==null)
                return TransactionFormResult(errors=com.bakir.makhzan.presentation.TransactionFormErrors(product="اختر الزبون والمنتج"))
            val r=TransactionFormLogic.validate(com.bakir.makhzan.presentation.AppState.of(staged,m.state.value.access,today),form.copy(date=today),null,m.now(),::newId){m.nextReceiptNo()}
            val tx=r.transaction ?: return TransactionFormResult(errors=com.bakir.makhzan.presentation.TransactionFormErrors(product="المنتج ${index+1}: "+(r.errors.product?:r.errors.qty?:r.errors.price?:"تحقق من البيانات")))
            saved.add(tx); staged=TransactionFormLogic.save(staged,tx)
        }
        var accepted=false
        commitThen({ db ->
            var next=db
            for(tx in saved) {
                val av=tx.truckId?.let { com.bakir.makhzan.core.logic.Ledger.trailerAvailable(next,it,tx.productId) } ?: com.bakir.makhzan.core.logic.Ledger.availableFor(next,tx.productId)
                if(tx.qty>av || com.bakir.makhzan.core.logic.Ledger.productGoingNegative(next,tx)!=null || !com.bakir.makhzan.core.logic.Ledger.trailerReservationValid(next,tx)) return@commitThen db
                next=TransactionFormLogic.save(next,tx)
            }
            accepted=true; next
        }) {
            if(accepted) { notify("تم تسجيل بيع ${saved.size} منتجات",cue=SoundCue.Add);onSaved(saved) }
            else notify("تغيّر المخزون، أعد تسجيل البيع",true)
        }
        return TransactionFormResult(saved.first())
    }

    fun checkDeleteTransaction(tx: Transaction): DeleteCheck = model?.let { DeleteRules.checkTransaction(it.state.value, tx) } ?: DeleteCheck()

    fun deleteTransaction(tx: Transaction) {
        val m = model ?: return
        commit { DeleteRules.deleteTransaction(it, tx.id, m.now()) }
        notify("تم حذف الحركة", cue = SoundCue.Delete)
    }

    // ------------------------------------------------------------ الزبائن والتسديدات
    fun saveCustomer(form: CustomerForm, editing: Customer?, onSaved: (Customer) -> Unit = {}): CustomerFormResult {
        val m = model ?: return CustomerFormResult()
        val r = CustomerFormLogic.validate(form, m.db, editing, m.now(), ::newId)
        r.customer?.let { c ->
            commitThen({ CustomerFormLogic.save(it, c) }) { onSaved(c) }
            notify(if (editing == null) "تمت إضافة الزبون" else "تم تحديث الزبون", cue = if (editing == null) SoundCue.Add else null)
        }
        return r
    }

    fun checkDeleteCustomer(c: Customer): DeleteCheck = model?.let { CustomerFormLogic.checkDelete(it.db, c) } ?: DeleteCheck()

    fun deleteCustomer(c: Customer) {
        val m = model ?: return
        commit { CustomerFormLogic.delete(it, c.id, m.now()) }
        notify("تم حذف الزبون", cue = SoundCue.Delete)
    }

    fun savePayment(form: PaymentForm, customerId: String, editing: Payment?, onSaved: (Payment) -> Unit = {}): PaymentFormResult {
        val m = model ?: return PaymentFormResult()
        val r = PaymentFormLogic.validate(if (editing == null) form.copy(date = today) else form, customerId, editing, m.now(), ::newId) { m.nextReceiptNo() }
        r.payment?.let { p ->
            commitThen({ PaymentFormLogic.save(it, p) }) { onSaved(p) }
            notify(
                if (editing != null) "تم تحديث القيد" else when (p.kind) { PaymentKind.Discount -> "تم تسجيل الخصم"; PaymentKind.Charge -> "تم تسجيل الزيادة"; else -> "تم تسجيل التسديد" },
                cue = if (editing == null && p.kind == PaymentKind.Payment) SoundCue.Payment else null,
            )
        }
        return r
    }

    fun deletePayment(p: Payment) {
        val m = model ?: return
        commit { PaymentFormLogic.delete(it, p.id, m.now()) }
        notify("تم حذف القيد", cue = SoundCue.Delete)
    }

    // ------------------------------------------------------------ التريلات
    fun saveTruck(form: TruckForm, editing: Truck?, onSaved: (Truck) -> Unit = {}): TruckFormResult {
        val m = model ?: return TruckFormResult()
        val r = TruckFormLogic.validate(form, editing, m.access.canSeeFinance, m.now(), ::newId)
        r.truck?.let { t ->
            commitThen({ TruckFormLogic.save(it, t) }) { onSaved(t) }
            notify(if (editing == null) "تمت إضافة التريلة — أضف منتجاتها الآن" else "تم تحديث التريلة", cue = if (editing == null) SoundCue.Add else null)
        }
        return r
    }

    suspend fun saveExpenses(initial: Truck, drafts: List<com.bakir.makhzan.presentation.ExpenseDraft>): String? {
        val m = model ?: return "البيانات غير جاهزة"
        return try {
            var validation: String? = null
            val error = withContext(Dispatchers.IO) {
                m.commit { db ->
                    val result = com.bakir.makhzan.presentation.TruckExpenses.apply(db, m.access, initial, drafts, m.now())
                    validation = result.error
                    result.database ?: db
                }
            }
            val failure = validation ?: error
            if (failure == null) notify("تم حفظ مصروفات التريلة", cue = SoundCue.Add)
            failure
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { android.util.Log.e("Makhzan", "Truck expenses", e); "تعذّر حفظ المصروفات" }
    }

    suspend fun saveIntake(truckId: String, lines: List<IntakeLine>): String? {
        val m = model ?: return "البيانات غير جاهزة"
        return try {
            var validation: String? = null
            val error = withContext(Dispatchers.IO) {
                m.commit { db ->
                    val result = TruckIntake.apply(db, m.access, truckId, lines, { m.now() }, ::newId)
                    validation = result.error
                    result.database ?: db
                }
            }
            val failure = validation ?: error
            if (failure == null) notify("حُفظت المنتجات وزاد المخزون", cue = SoundCue.Add)
            failure
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { android.util.Log.e("Makhzan", "Truck intake", e); "تعذّر حفظ المنتجات" }
    }

    /** إنهاء التريلة يدوياً (تاريخ انتهاء = اليوم) أو إلغاء الانتهاء اليدوي. */
    fun setTruckClosed(t: Truck, close: Boolean) {
        val m = model ?: return
        if (!allow(Perm.TRUCKS_EDIT, "تعديل التريلات")) return
        commit { TruckFormLogic.setClosed(it, t.id, close, today, m.now()) }
        notify(if (close) "أُنهيت التريلة" else "أُعيد فتح التريلة")
    }

    fun checkDeleteTruck(t: Truck): DeleteCheck = model?.let { TruckFormLogic.checkDelete(it.db, t) } ?: DeleteCheck()

    fun deleteTruck(t: Truck) {
        val m = model ?: return
        commit { TruckFormLogic.delete(it, t.id, m.now()) }
        notify("تم حذف التريلة", cue = SoundCue.Delete)
    }

    // ------------------------------------------------------------ الرسائل (وصل، تذكير، كشف حساب)
    fun saleReceipt(tx: Transaction): ComposedMessage = messaging.saleReceipt(tx)
    fun paymentReceipt(p: Payment): ComposedMessage? = messaging.paymentReceipt(p)
    fun reminderFor(c: Customer): ComposedMessage = messaging.reminderFor(c)
    fun statement(c: Customer): ComposedMessage = messaging.statement(c, today)
    fun whatsAppLink(m: ComposedMessage, text: String): String = messaging.link(m, text)

    /** بعد فتح واتساب: يسجّل الرسالة «مُرسلة» في الطابور. */
    fun recordSent(m: ComposedMessage, text: String, existing: OutboundMessage?) {
        val model = model ?: return
        if (!messaging.canRecord(m.kind)) return
        commitThen({ messaging.recordSent(it, m, text, existing, model.now()) }) { notify("تم تسجيل الإرسال") }
    }

    fun skipReminder(messageId: String) {
        val m = model ?: return
        commit { Reminders.skip(it, messageId, m.now()) }
    }

    suspend fun teamMembers() = withContext(Dispatchers.IO) { cloud.teamMembers() }
    suspend fun teamMessages(peer: String?, before: String? = null) = withContext(Dispatchers.IO) {
        val remote = cloud.teamMessages(peer, before)
        if (before != null) remote else (remote + teamPending(peer)).distinctBy { it.id }.sortedBy { it.cursor }
    }
    fun teamPending(peer: String?) = model?.me?.userId?.let { teamOutbox.pending(it, peer) }.orEmpty()
    suspend fun sendTeamMessage(id: String, peer: String?, body: String) = withContext(Dispatchers.IO) {
        val uid = model?.me?.userId ?: error("سجّل الدخول أولاً")
        teamOutbox.queue(uid,id,peer,body)
        teamOutbox.flush(uid,cloud) { model?.me?.userId == uid }
    }

    fun generateReminders() {
        scope.launch(Dispatchers.IO) {
            try {
                val n = cloud.generateReminders(false)
                notify(if (n == 0) "لا تذكيرات جديدة الآن" else "أُنشئ ${Display.num(java.math.BigDecimal(n))} تذكير جديد")
            } catch (e: CloudException) {
                notify(e.userMessage, isError = true, cue = if (e.kind == CloudErrorKind.Network) SoundCue.Warning else null)
            }
        }
    }

    fun saveReminderSettings(cfg: ReminderSettings) {
        scope.launch(Dispatchers.IO) {
            try {
                cloud.updateShop(ShopPatch(reminders = cfg))
                notify("تم حفظ إعدادات التذكير")
            } catch (e: CloudException) {
                notify(e.userMessage, isError = true, cue = if (e.kind == CloudErrorKind.Network) SoundCue.Warning else null)
            }
        }
    }

    // ------------------------------------------------------------ المستخدمون (للمدير)
    fun loadUsers() {
        _users.value = _users.value.copy(loading = true, error = null)
        scope.launch(Dispatchers.IO) {
            try {
                val list = cloud.listUsers()
                _users.value = UsersUi(UserItem.sorted(list, model?.access?.me?.userId ?: ""), loading = false, loaded = true)
            } catch (e: CloudException) {
                _users.value = _users.value.copy(loading = false, error = e.userMessage)
            }
        }
    }

    suspend fun catalog(): PermissionCatalog? = catalog ?: try {
        withContext(Dispatchers.IO) { cloud.catalog() }.also { catalog = it }
    } catch (e: CloudException) {
        notify(e.userMessage, isError = true, cue = if (e.kind == CloudErrorKind.Network) SoundCue.Warning else null)
        null
    }

    /** ينشئ المستخدم أو يعدّله. يُرجع رسالة الخطأ أو null عند النجاح. */
    suspend fun saveUser(form: UserForm, editing: CloudUser?): Pair<String?, com.bakir.makhzan.presentation.UserFormErrors?> {
        return when (val r = UserFormLogic.validate(form, editing, catalog)) {
            is UserFormResult.Invalid -> null to r.errors
            is UserFormResult.Create, is UserFormResult.Update -> try {
                withContext(Dispatchers.IO) {
                    if (r is UserFormResult.Create) cloud.createUser(r.user) else if (r is UserFormResult.Update) cloud.updateUser(r.userId, r.patch)
                }
                notify(if (editing == null) "تم إنشاء المستخدم" else "تم تحديث المستخدم", cue = if (editing == null) SoundCue.Add else null)
                loadUsers()
                null to null
            } catch (e: CloudException) {
                (if (e.kind == CloudErrorKind.Conflict) "اسم الدخول هذا مستعمل مسبقاً" else e.userMessage) to null
            }
        }
    }

    suspend fun setPassword(user: CloudUser, password: String): String? {
        UserFormLogic.passwordError(password)?.let { return it }
        return try {
            withContext(Dispatchers.IO) { cloud.setPassword(user.id, password) }
            notify("تم تغيير كلمة المرور")
            null
        } catch (e: CloudException) {
            e.userMessage
        }
    }

    fun toggleUser(user: CloudUser, active: Boolean) {
        scope.launch(Dispatchers.IO) {
            try {
                cloud.updateUser(user.id, com.bakir.makhzan.core.cloud.UserPatch(active = active))
                notify(if (active) "تم تفعيل الحساب" else "تم تعطيل الحساب")
                loadUsers()
            } catch (e: CloudException) {
                notify(e.userMessage, isError = true, cue = if (e.kind == CloudErrorKind.Network) SoundCue.Warning else null)
            }
        }
    }


}
