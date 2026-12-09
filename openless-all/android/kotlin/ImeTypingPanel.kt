package com.openless.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

internal class ImeTypingPanel(
    context: Context,
    private val palette: ImePalette,
    header: View,
    private val onAction: (ImeKeyAction) -> Unit,
    private val onFeedback: () -> Unit,
    private val onVoiceStart: () -> Boolean,
    private val onVoiceEnd: (cancelled: Boolean) -> Unit,
    interfaceEnglish: Boolean = false,
    interactionPolicy: ImeInteractionPolicy = ImeInteractionPolicy.DEFAULT,
    private val onClearPreedit: () -> Unit = {},
    private val onClearField: () -> Unit = {},
    private val onCommitRawPreedit: () -> Unit = {},
    private val onCursorMove: (Int) -> Unit = {},
    private val onDeleteWord: () -> Unit = {},
    private val onDeleteGesture: (Int, Boolean, Boolean) -> Boolean = { _, _, _ -> false },
    private val onLetterTouch: (String, Float, Float, List<Pair<Float, Float>>) -> Boolean = { _, _, _, _ -> false },
    private val collectLetterTrace: () -> Boolean = { false },
    private val preferGlide: () -> Boolean = { false },
    private val onSystemInputMethod: () -> Unit = {},
    private val onToolbarVoice: () -> Unit = {},
    private val onToolbarSettings: () -> Unit = {},
    private val onHideKeyboard: () -> Unit = {},
    private val onLiteral: (String) -> Boolean = { false },
    private val onPreeditCursor: (Int) -> Boolean = { false },
    private val onClipboard: () -> Unit = {},
    private val onKeyboardChoice: (String) -> Unit = {},
    private val onRequestFeature: (String) -> ImeLiveSession? = { null },
    private val onExitFeature: () -> Unit = {},
    private val onDimensionsChanged: () -> Unit = {},
    private val selectedKeyboard: () -> String = { "pinyin26" },
    private val onToolbarRoute: ((String)->Unit)? = null,
    private val onExtensionHeightChanged: (Int) -> Unit = {},

) : LinearLayout(context) {
    internal data class Candidate(
        val label: String,
        val select: () -> Unit,
        val forget: (() -> Unit)? = null,
    )

    private var keyboardForm=ImeKeyboardForm.Normal
    private var localFont=ImeLocalFont.System
    private var floatingOffset=0.5f
    private var floatingTop=0
    private var shellManaged = false
    fun useFlexShell() { shellManaged=true; handControls.visibility=GONE; setPadding(0,0,0,paddingBottom); requestLayout() }
    var onPresentationChanged:(()->Unit)?=null
    val isFloatingForm:Boolean get()=keyboardForm==ImeKeyboardForm.Floating
    fun floatingBounds():android.graphics.Rect=android.graphics.Rect(paddingLeft,paddingTop,width-paddingRight,height-paddingBottom)
    override fun onDraw(canvas:Canvas){super.onDraw(canvas);if(isFloatingForm){val r=floatingBounds();canvas.drawRoundRect(RectF(r),dpf(12f),dpf(12f),Paint().apply{color=palette.surface})}}
    fun setLiveSuggestionChips(chips:List<Candidate>) {
        liveSuggestionStrip.removeAllViews()
        liveSuggestionStrip.visibility=if(chips.isEmpty())GONE else VISIBLE
        if(chips.isEmpty())return
        val row=LinearLayout(context).apply{orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        chips.forEachIndexed { index,item ->
            val chip=label(item.label,13f).apply{
                tag="ime-live-suggestion-$index";setTextColor(palette.accent);setPadding(dp(12),0,dp(12),0)
                maxLines=1;maxWidth=dp(240);ellipsize=android.text.TextUtils.TruncateAt.END
                isClickable=true;isFocusable=true
                setOnClickListener{if(isAttachedToWindow&&!listening&&!processing)item.select()}
            }
            row.addView(chip,LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.MATCH_PARENT))
        }
        liveSuggestionStrip.addView(row,ViewGroup.LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.MATCH_PARENT))
    }
    private var compactHeader: ImeKeyboardHeader? = null
    private var toolsExpanded = false
    private var localPanel: View? = null
    // LinearLayout owns normal keyboard sizing; the adjustment sheet is a
    // zero-flow child laid over the entire keyboard, including its toolbar.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        (localPanel as? ImeDockedPositionEditor)?.measure(
            View.MeasureSpec.makeMeasureSpec(measuredWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(measuredHeight, View.MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        (localPanel as? ImeDockedPositionEditor)?.layout(0, 0, width, height)
    }
    private fun hasSubPanel() = toolsPanel.visibility == VISIBLE || localPanel != null ||
        body.findViewWithTag<View>("ime-kaomoji-panel") != null || aiPanelFrame.visibility == VISIBLE ||
        studioInkFrame.visibility == VISIBLE || studioControls.visibility == VISIBLE || experimentHistory.visibility == VISIBLE
    private fun coversCandidates() = symbolsVisible || toolsPanel.visibility == VISIBLE || localPanel != null ||
        body.findViewWithTag<View>("ime-kaomoji-panel") != null || experimentHistory.visibility == VISIBLE
    internal data class Presentation(val tools:Boolean, val feature:Boolean, val ai:Boolean, val ink:Boolean, val position:Boolean, val scroll:Int)
    fun presentation() = Presentation(toolsExpanded,featureOpen,aiPanelFrame.visibility==VISIBLE,studioInkFrame.visibility==VISIBLE,
        localPanel?.tag=="ime-position-editor",(localPanel as? ViewGroup)?.getChildAt(0)?.scrollY ?: 0)
    /** Retire a renderer without ending the model's tool ownership. */
    private var rendererDetached=false
    fun detachRenderer() { rendererDetached=true;featureOpen=false;cancelInteractions() }
    fun restorePresentation(state:Presentation) {
        toolsExpanded=state.tools;featureOpen=state.feature
        studioControls.visibility=if(state.tools)VISIBLE else GONE
        aiPanelFrame.visibility=if(state.ai)VISIBLE else GONE
        studioInkFrame.visibility=if(state.ink)VISIBLE else GONE
        onExtensionHeightChanged(if(state.ai)dp(214)else 0)
        if(state.position) {
            showPositionEditor()
            localPanel?.let { panel ->
                panel.addOnLayoutChangeListener(object:View.OnLayoutChangeListener {
                    override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,oldL:Int,oldT:Int,oldR:Int,oldB:Int) {
                        v.removeOnLayoutChangeListener(this)
                        if(localPanel===v)(v as? ViewGroup)?.getChildAt(0)?.scrollTo(0,state.scroll)
                    }
                })
            }
        }
        updateGridAccessibility()
    }
    private fun closePanels() {
        cancelInteractions()
        if (featureOpen) { featureOpen=false; onExitFeature() }
        grid.cancelTouch(); toolsPanel.visibility=GONE; candidateStrip.closeExpanded()
        localPanel?.let { (it.parent as? ViewGroup)?.removeView(it) }; localPanel=null
        body.findViewWithTag<View>("ime-kaomoji-panel")?.let { body.removeView(it) }
        aiPanelFrame.visibility=GONE; onExtensionHeightChanged(0); studioInkFrame.visibility=GONE; studioControls.visibility=GONE
        experimentHistory.visibility=GONE; experimentActions.visibility=GONE; toolsExpanded=false
        topSlot.visibility=VISIBLE
        candidateStrip.visibility=if(candidates.isNotEmpty() || !candidatePreedit.isNullOrEmpty())VISIBLE else GONE
        compactHeader?.setCandidatesActive(candidateStrip.visibility==VISIBLE)
        updateGridAccessibility()
    }
    private var featureOpen = false
    private fun bindHeaderVoice() { compactHeader?.bindVoiceHold({
        if(listening || processing) false else {
            holdingVoice=true
            val accepted=onVoiceStart()
            if(!accepted)holdingVoice=false
            renderVoice(voiceMessage.text.toString(),listening,processing)
            accepted
        }
    }, { cancelled -> holdingVoice=false; onVoiceEnd(cancelled); renderVoice(voiceMessage.text.toString(),listening,processing) }) }
    private fun showLocal(content: View) {
        closePanels()
        if (content is android.widget.ScrollView) {
            content.isFillViewport = true
            content.overScrollMode = View.OVER_SCROLL_NEVER
            content.setBackgroundColor(palette.surface)
        }
        // The stationary, opaque viewport must outlive the scrolling child.
        // Painting only the list leaves empty/overscrolled portions transparent.
        val viewport = FrameLayout(context).apply {
            tag = content.tag
            isClickable = true
            setBackgroundColor(palette.surface)
            clipChildren = true; clipToPadding = true
            addView(content, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        localPanel=viewport
        body.addView(viewport,FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
        candidateStrip.visibility=GONE; compactHeader?.visibility=VISIBLE; updateGridAccessibility()
    }
    fun openTool(id: String) {
        if (id == "voice") { onToolbarVoice(); return }
        if(listening || processing)return
        closePanels()
        when(id) {
            "system" -> onSystemInputMethod()
            "settings" -> onToolbarSettings()
            "resize" -> showPositionEditor()
            "numbers" -> onAction(ImeKeyAction.ToggleNumbers)
            "language" -> onAction(ImeKeyAction.Language)
            "kaomoji" -> openEmojiPanel()
            "clipboard" -> onClipboard()
            "customize" -> showToolbarEditor()
            "modes" -> showLocal(ImeKeyboardPicker(context, palette, selectedKeyboard()) { choice ->
                if (!listening && !processing) { closePanels(); onFeedback(); onKeyboardChoice(choice) }
            })
            "floating" -> saveForm(if(isFloatingForm)ImeKeyboardForm.Normal else ImeKeyboardForm.Floating)
            "onehand" -> saveForm(ImeKeyboardForm.Right)
            "polish", "translation", "handwriting" -> {
                val owner=onRequestFeature(id)
                if(owner==null) { showChoices(listOf("请在普通文本框中确认草稿后重试" to {closePanels()}, "键盘设置" to onToolbarSettings)); return }
                featureOpen=true
                setStudioOwner(owner)
                toolsExpanded=true; studioControls.visibility=VISIBLE
                if(id=="polish") { aiPanelFrame.visibility=VISIBLE; onExtensionHeightChanged(dp(214)) }
                if(id=="handwriting") studioInkFrame.visibility=VISIBLE
                compactHeader?.visibility=VISIBLE; updateGridAccessibility()
            }
        }
    }
    private fun saveForm(form: ImeKeyboardForm) {
        uxPrefs.edit().putString("ime_keyboard_form",form.name).apply(); setKeyboardForm(form)
    }
    private fun showChoices(items: List<Pair<String, () -> Unit>>) {
        val list=LinearLayout(context).apply { orientation=VERTICAL; setBackgroundColor(palette.surface) }
        items.forEach { (title,action) -> list.addView(label(title,16f).apply {setOnClickListener{action()}},LayoutParams(LayoutParams.MATCH_PARENT,dp(44))) }
        showLocal(android.widget.ScrollView(context).apply { addView(list) })
    }
    private fun showToolbarEditor() {
        showLocal(ImeToolbarEditor(context, palette, uxPrefs, onClose = { closePanels() }) {
            compactHeader?.refreshToolbar(); bindHeaderVoice()
        })
        // The selected-slot row replaces, rather than duplicates, the toolbar.
        topSlot.visibility = GONE
    }
    private fun showPositionEditor() {
        closePanels()
        // This tool always previews the full-width docked keyboard. Floating
        // geometry belongs exclusively to the shell's corner gestures.
        saveForm(ImeKeyboardForm.Normal)
        val editor = ImeDockedPositionEditor(context, uxPrefs, onDimensionsChanged) { closePanels() }
        localPanel = editor
        addView(editor, LayoutParams(0, 0))
        candidateStrip.visibility = GONE
        updateGridAccessibility()
        onDimensionsChanged()
    }
    internal fun bottomBackgroundColor(): Int = if (isFloatingForm || candidateExpanded || toolsPanel.visibility == VISIBLE || localPanel != null ||
        body.findViewWithTag<View>("ime-kaomoji-panel") != null || studioInkFrame.visibility == VISIBLE ||
        experimentHistory.visibility == VISIBLE || t9Panel.visibility == VISIBLE || voiceSheet.visibility == VISIBLE
    ) palette.surface else palette.gradientEnd
    private fun keyboardBackground() = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(palette.surface, palette.gradientEnd))
    private val studioControls=LinearLayout(context).apply{orientation=VERTICAL;visibility=GONE}
    private val aiPanelFrame=FrameLayout(context).apply{visibility=GONE;isClickable=true;setBackgroundColor(palette.surface)}
    private val aiText=label("",13f).apply{maxLines=Int.MAX_VALUE;gravity=Gravity.START;setPadding(dp(8),0,dp(8),0)}
    private var aiInsert:android.widget.Button?=null
    private var aiReplace:android.widget.Button?=null
    private val aiGenerate=mutableListOf<android.widget.Button>()
    private val studioText=label("",12f).apply{maxLines=4;setPadding(dp(8),0,dp(8),0)}
    private val studioInkFrame=FrameLayout(context).apply{visibility=GONE;setBackgroundColor(palette.surface)}
    private var studioCanvas:ImeHandwritingView?=null
    private var studioOwner:ImeLiveSession?=null
    fun setStudioOwner(model:ImeLiveSession){
        studioCanvas?.isEnabled=!model.blocked
        if(studioOwner===model){if(model.blocked){aiInsert?.isEnabled=false;aiReplace?.isEnabled=false;aiGenerate.forEach{it.isEnabled=false}};return};grid.cancelTouch();inkPointer=false;letterInk.reset();studioOwner=model;
        // Presentation preferences never bypass the experimental editor/privacy gate.
        floatingOffset=uxPrefs.getInt("ime_floating_x",50)/100f
        floatingTop=dp(uxPrefs.getInt("ime_floating_y",0))
        setKeyboardForm(ImeKeyboardForm.entries.firstOrNull { it.name == uxPrefs.getString("ime_keyboard_form", null) } ?: ImeKeyboardForm.Normal)
        setLocalFont(ImeLocalFont.entries.firstOrNull { it.name == uxPrefs.getString("ime_local_font", null) } ?: ImeLocalFont.System)
        refreshSymbolLayouts(model)
        studioCanvas?.reset();studioCanvas=null;studioControls.removeAllViews();studioInkFrame.removeAllViews();studioInkFrame.visibility=GONE;aiPanelFrame.removeAllViews();aiPanelFrame.visibility=GONE
        studioControls.visibility=if(toolsExpanded && (model.aiEnabled||model.translationEnabled||model.handwritingEnabled))VISIBLE else GONE
        aiGenerate.clear();aiInsert=null;aiReplace=null
        if(model.aiEnabled){
            (aiText.parent as? android.view.ViewGroup)?.removeView(aiText)
            val aiPanel=LinearLayout(context).apply{orientation=VERTICAL}
            studioControls.addView(android.widget.Button(context).apply{text="润色预览";setOnClickListener{if(studioOwner===model&&!model.blocked&&!listening&&!processing){grid.cancelTouch();inkPointer=false;letterInk.reset();aiPanelFrame.visibility=if(aiPanelFrame.visibility==VISIBLE)GONE else VISIBLE;onExtensionHeightChanged(if(aiPanelFrame.visibility==VISIBLE)dp(214)else 0)}}},LayoutParams(LayoutParams.MATCH_PARENT,dp(34)))
            val operations=LinearLayout(context)
            for((operation,title) in listOf("ask" to "Ask","polish" to "轻润色","expand" to "扩写","outline" to "要点整理")){
                val button=android.widget.Button(context).apply{text=title;textSize=12f;maxLines=1;setPadding(0,0,0,0);setOnClickListener{
                    if(model.blocked||!isAttachedToWindow||listening||processing)return@setOnClickListener
                    val dialog=android.app.AlertDialog.Builder(context).setTitle("发送至已配置 AI provider？").setMessage("仅发送当前选区或键盘草稿（最多1024字），不发送字段全文。生成只预览，须另行点击插入或替换。空选区时请先输入草稿；拼音可先采用首选词。").setNegativeButton("取消",null).setPositiveButton("生成预览"){_,_->if(studioOwner===model)model.generateAi(operation)}.create()
                    dialog.window?.setType(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG);dialog.window?.attributes=dialog.window?.attributes?.apply{token=this@ImeTypingPanel.windowToken};dialog.show()
                }}
                aiGenerate.add(button);operations.addView(button,LayoutParams(0,dp(48),1f))
            }
            aiPanel.addView(operations)
            aiPanel.addView(android.widget.ScrollView(context).apply{addView(aiText)},LayoutParams(LayoutParams.MATCH_PARENT,0,1f))
            val actions=LinearLayout(context)
            for(title in listOf("采用首选词","插入","替换选区","取消AI")){
                val button=android.widget.Button(context).apply{text=title;textSize=12f;maxLines=1;setPadding(0,0,0,0);setOnClickListener{if(studioOwner===model&&!model.blocked&&!listening&&!processing)when(title){"采用首选词"->model.adoptTranslationSource();"插入"->model.applyAi(false);"替换选区"->model.applyAi(true);else->model.cancelAi()}}}
                if(title=="插入"){aiInsert=button;button.isEnabled=false};if(title=="替换选区"){aiReplace=button;button.isEnabled=false};actions.addView(button,LayoutParams(0,dp(48),1f))
            }
            aiPanel.addView(actions);aiPanelFrame.addView(aiPanel,FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
        }
        if(model.translationEnabled){studioControls.addView(studioText,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT));val row=LinearLayout(context)
            listOf(Candidate("源语言",{model.cycleTranslationLanguage(true)}),Candidate("目标语言",{model.cycleTranslationLanguage(false)}),Candidate("采用首选词",{model.adoptTranslationSource()}),Candidate("取消",{model.cancelTranslation()}),Candidate("译文上屏",{model.commitTranslation()})).forEach{item->row.addView(label(item.label,11f).apply{gravity=Gravity.CENTER;setOnClickListener{if(isAttachedToWindow&&!listening&&!processing)item.select()}},LayoutParams(0,dp(34),1f))};studioControls.addView(row)
        }
        if(model.handwritingEnabled){val row=LinearLayout(context);listOf(Candidate("手写 / 键盘",{studioInkFrame.visibility=if(studioInkFrame.visibility==VISIBLE)GONE else VISIBLE}),Candidate("清空笔画",{studioCanvas?.clear()}),Candidate("退笔 / 退格",{if(studioCanvas?.backstroke()!=true)model.backspace()})).forEach{item->row.addView(label(item.label,12f).apply{gravity=Gravity.CENTER;setOnClickListener{if(isAttachedToWindow&&!listening&&!processing)item.select()}},LayoutParams(0,dp(32),1f))};studioControls.addView(row)
            studioCanvas=ImeHandwritingView(context){value->model.recognizeInk(value)};studioInkFrame.addView(studioCanvas,FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
        }
    }
    fun showHandwritingKeyboard(enabled: Boolean) {
        if (!enabled || studioOwner?.handwritingEnabled != true || hasSubPanel() && studioInkFrame.visibility != VISIBLE) return
        studioInkFrame.visibility = VISIBLE
        if (studioInkFrame.findViewWithTag<View>("ime-handwriting-language") == null) {
            (studioCanvas?.layoutParams as? FrameLayout.LayoutParams)?.let { it.bottomMargin = dp(40); studioCanvas?.layoutParams = it }
            val row = LinearLayout(context)
            row.addView(label("中/EN", 15f).apply {
                tag = "ime-handwriting-language"; gravity = Gravity.CENTER
                keyboardSwipe.bind(this)
            }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            row.addView(label("清空", 15f).apply { gravity = Gravity.CENTER; setOnClickListener { studioCanvas?.clear() } }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            row.addView(label("⌫", 20f).apply { gravity = Gravity.CENTER; setOnClickListener { if (studioCanvas?.backstroke() != true) onAction(ImeKeyAction.Backspace) } }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            row.addView(label("空格", 15f).apply { gravity = Gravity.CENTER; setOnClickListener { onAction(ImeKeyAction.Space) } }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            studioInkFrame.addView(row, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(40), Gravity.BOTTOM))
        }
        updateGridAccessibility()
    }
    fun renderStudio(state:ImeStudioState){aiText.text="AI 源文：${state.aiSource}\n结果预览：${state.aiPreview}\n${state.aiStatus}";aiInsert?.isEnabled=state.aiPreview.isNotEmpty()&&!state.aiBusy&&studioOwner?.blocked!=true;aiReplace?.isEnabled=state.aiPreview.isNotEmpty()&&state.aiSelection&&!state.aiBusy&&studioOwner?.blocked!=true;aiGenerate.forEach{it.isEnabled=!state.aiBusy&&studioOwner?.blocked!=true};studioText.text="${state.source} → ${state.target} · 源文：${state.raw.take(100)}\n译文：${state.preview?.take(100)?:"—"}  ${state.status}";studioCanvas?.setInk(state.ink);letterInk.setInk(state.ink)}
    private fun displayTypeface(bold:Boolean=false):Typeface = Typeface.create(localFont.family,if(bold)Typeface.BOLD else Typeface.NORMAL)
    internal fun setKeyboardForm(form:ImeKeyboardForm) {
        grid.cancelTouch();inkPointer=false;letterInk.reset();studioCanvas?.reset()
        keyboardForm=form
        val (left,right)=if(shellManaged)0 to 0 else form.insets(width,floatingOffset)
        setPadding(left,0,right,paddingBottom)
        handControls.visibility=if(!shellManaged && (form==ImeKeyboardForm.Left || form==ImeKeyboardForm.Right))VISIBLE else GONE
        handControls.post { positionHandControls() }
        background = if (isFloatingForm) android.graphics.drawable.ColorDrawable(Color.TRANSPARENT) else keyboardBackground()
        grid.requestLayout();requestLayout();invalidate();onPresentationChanged?.invoke()
    }
    internal fun setLocalFont(font:ImeLocalFont) {
        grid.cancelTouch();localFont=font
        fun apply(view:View) { if(view is TextView)view.typeface=displayTypeface();if(view is ViewGroup)for(i in 0 until view.childCount)apply(view.getChildAt(i)) }
        apply(this);candidateStrip.setDisplayFamily(font.family);grid.refreshKeyVisuals();requestLayout();invalidate()
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        if(w!=oldw||h!=oldh){compactHeader?.cancelInteractions();cancelT9Delete?.invoke();grid.cancelTouch();inkPointer=false;letterInk.reset();val (left,right)=if(shellManaged)0 to 0 else keyboardForm.insets(w,floatingOffset);setPadding(left,0,right,paddingBottom);positionHandControls();grid.requestLayout()}
    }
    var onLocalCard:((ImeLiveSession)->Unit)?=null
    private val experimentActions=LinearLayout(context).apply{visibility=GONE}
    private val experimentHistory=android.widget.ScrollView(context).apply{visibility=GONE;setBackgroundColor(palette.surface)}
    fun setExperimentalHistory(items:List<Candidate>) {
        experimentHistory.removeAllViews();experimentHistory.visibility=if(items.isEmpty())GONE else VISIBLE
        updateGridAccessibility()
        if(items.isEmpty())return
        val list=LinearLayout(context).apply{orientation=VERTICAL}
        items.forEach{item->list.addView(label(item.label,16f).apply{setPadding(dp(12),dp(8),dp(12),dp(8));setOnClickListener{if(isAttachedToWindow&&!listening&&!processing)item.select()}},LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))}
        experimentHistory.addView(list)
    }
    fun clearExperiment(preservePresentation:Boolean=false, preserveTouch:Boolean=false) { cancelT9Delete?.invoke();featureOpen=false; if(!preservePresentation){setKeyboardForm(ImeKeyboardForm.Normal);setLocalFont(ImeLocalFont.System)};if(!preserveTouch)grid.cancelTouch();inkPointer=false;symbolHeld=false;pendingT9=null;studioOwner=null;sidebarSymbols=listOf("，","。","？","！","、","；","：","…");pageSymbols=sidebarSymbols;symbolQuickRow.removeAllViews();symbolQuickRow.visibility=GONE;t9Panel.removeAllViews();letterInk.reset();studioControls.visibility=GONE;studioInkFrame.visibility=GONE;studioCanvas?.reset();studioCanvas=null;aiText.text="";aiInsert=null;aiReplace=null;aiGenerate.clear();aiPanelFrame.visibility=GONE;onExtensionHeightChanged(0);aiPanelFrame.removeAllViews();studioText.text="";studioInkFrame.removeAllViews();studioControls.removeAllViews();experimentActions.visibility=GONE;t9Panel.visibility=GONE;experimentHistory.visibility=GONE }
    fun submitExperimentActions(model:ImeLiveSession, empty:Boolean, history:()->Unit, systemCode:(()->Unit)?=null) {
        experimentActions.removeAllViews();experimentActions.visibility=if(toolsExpanded)VISIBLE else GONE
        experimentActions.addView(label(keyboardForm.title,12f).apply{tag="ime-form";gravity=Gravity.CENTER;setOnClickListener{if(!model.blocked&&!listening&&!processing){saveForm(keyboardForm.next());text=keyboardForm.title}}},LayoutParams(0,LayoutParams.MATCH_PARENT,1f))
        experimentActions.addView(label(localFont.title,12f).apply{tag="ime-font";gravity=Gravity.CENTER;setOnClickListener{if(!model.blocked&&!listening&&!processing){setLocalFont(localFont.next());text=localFont.title}}},LayoutParams(0,LayoutParams.MATCH_PARENT,1f))
        listOf(Candidate("文字卡片",{if(!model.blocked)onLocalCard?.invoke(model)})).plus(if(empty&&model.clipboardEnabled)listOf(Candidate("导入 / 剪贴板历史",history))else emptyList()).plus(if(empty&&systemCode!=null)listOf(Candidate("系统验证码",systemCode))else emptyList()).forEach{item->experimentActions.addView(label(item.label,13f).apply{gravity=Gravity.CENTER;setOnClickListener{if(isAttachedToWindow&&!listening&&!processing)item.select()}},LayoutParams(0,LayoutParams.MATCH_PARENT,1f))}
    }
    private var sidebarSymbols=listOf("，","。","？","！","、","；","：","…")
    private var pageSymbols=sidebarSymbols
    private val symbolQuickRow=LinearLayout(context).apply{tag="ime-symbol-shortcuts";orientation=HORIZONTAL;visibility=GONE}
    private var symbolsVisible=false
    private var symbolHeld=false
    private var pendingT9:(()->Unit)?=null
    private var lastT9Syllables:List<Candidate> = emptyList()
    private fun symbolTouch(view:View,event:MotionEvent):Boolean {when(event.actionMasked){MotionEvent.ACTION_DOWN->symbolHeld=true;MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{symbolHeld=false;view.post{val pending=pendingT9;pendingT9=null;pending?.invoke();paintPageSymbols()}}};return false}
    fun refreshSymbolLayouts(owner:ImeLiveSession){owner.symbolLayout("sidebar"){updateSymbols("sidebar",it,owner)};owner.symbolLayout("page"){updateSymbols("page",it,owner)}}
    private fun sendSymbol(channel:String,symbol:String){val owner=studioOwner?:return;owner.symbolInput(channel,symbol){updateSymbols(channel,it,owner)}}
    private fun updateSymbols(channel:String,values:List<String>,owner:ImeLiveSession){post{if(studioOwner!==owner)return@post;if(channel=="page"){pageSymbols=values;paintPageSymbols()}else{sidebarSymbols=values;if(t9Panel.visibility==VISIBLE)setExperimentalT9(true,lastT9Syllables)}}}
    private fun paintPageSymbols(){
        if(!symbolsVisible){symbolQuickRow.visibility=GONE;return}
        if(grid.pointerIsActive()||symbolHeld)return
        symbolQuickRow.removeAllViews();symbolQuickRow.visibility=if(hasSubPanel())GONE else VISIBLE
        val values = if (studioOwner == null) listOf("?", "'", "×", ":", ".", "-", "/") else pageSymbols
        values.take(8).forEach { symbol ->
            symbolQuickRow.addView(label(symbol,19f).apply {
                gravity=Gravity.CENTER; setOnTouchListener{v,e->symbolTouch(v,e)}
                setOnClickListener { if(!listening&&!processing) {
                    if(studioOwner == null) onAction(ImeKeyAction.Text(symbol)) else sendSymbol("page",symbol)
                } }
            }, LayoutParams(0,LayoutParams.MATCH_PARENT,1f))
        }
        symbolQuickRow.addView(label("×", 25f).apply {
            tag="ime-symbols-close"; contentDescription="返回字母键盘"
            setTextColor(palette.secondaryText)
            setOnClickListener { if(!listening&&!processing) onAction(ImeKeyAction.ToggleNumbers) }
        }, LayoutParams(dp(38),LayoutParams.MATCH_PARENT))
    }
    private val t9Panel = LinearLayout(context).apply { orientation=HORIZONTAL; visibility=GONE; setBackgroundColor(palette.surface) }
    fun setExperimentalT9(enabled:Boolean, syllables:List<Candidate>) {
        lastT9Syllables=syllables
        if(symbolHeld || t9DeleteActive || keyboardSwipe.tracking){pendingT9={setExperimentalT9(enabled,syllables)};return}
        t9Panel.removeAllViews();t9Panel.visibility=if(enabled)VISIBLE else GONE
        if(!enabled)return
        val left=LinearLayout(context).apply{orientation=VERTICAL}
        sidebarSymbols.forEach { symbol ->
            left.addView(label(symbol,18f).apply {
                gravity=Gravity.CENTER
                setOnTouchListener { v,e -> symbolTouch(v,e) }
                setOnClickListener { if(!listening&&!processing)sendSymbol("sidebar",symbol) }
            },LayoutParams(LayoutParams.MATCH_PARENT,dp(36)))
        }
        left.addView(label("更多符号",12f).apply{gravity=Gravity.CENTER;setOnClickListener{if(!listening&&!processing&&studioOwner?.blocked==false){val values=listOf("、","；","：","…","—","（","）","@","#","%","+","-","/","=","&","*");setExperimentalHistory(values.map{symbol->Candidate(symbol,{sendSymbol("sidebar",symbol);experimentHistory.visibility=GONE})})}}},LayoutParams(LayoutParams.MATCH_PARENT,dp(36)))
        val syllableList=LinearLayout(context).apply{orientation=VERTICAL}
        if(syllables.isEmpty())syllableList.addView(label("九键音节",12f).apply{gravity=Gravity.CENTER},LayoutParams(LayoutParams.MATCH_PARENT,dp(40)))
        syllables.forEach{item->syllableList.addView(label(item.label,17f).apply{setPadding(dp(8),dp(8),dp(8),dp(8));setOnClickListener{if(isAttachedToWindow&&!listening&&!processing)item.select()}},LayoutParams(LayoutParams.MATCH_PARENT,dp(40)))}
        val sidebar=LinearLayout(context).apply{orientation=VERTICAL}
        sidebar.addView(android.widget.ScrollView(context).apply{addView(syllableList)},LayoutParams(LayoutParams.MATCH_PARENT,dp(80)))
        sidebar.addView(android.widget.ScrollView(context).apply{addView(left)},LayoutParams(LayoutParams.MATCH_PARENT,0,1f))
        t9Panel.addView(sidebar,LayoutParams(dp(70),LayoutParams.MATCH_PARENT))
        val keys=LinearLayout(context).apply{orientation=VERTICAL}
        listOf(listOf("1 ·","2 abc","3 def"),listOf("4 ghi","5 jkl","6 mno"),listOf("7 pqrs","8 tuv","9 wxyz"),listOf("中/EN","空格","⌫")).forEach{values->
            val row=LinearLayout(context)
            values.forEach { value ->
                val action = when (value) { "⌫" -> ImeKeyAction.Backspace; "空格" -> ImeKeyAction.Space; "中/EN" -> ImeKeyAction.Language; "1 ·" -> ImeKeyAction.Text("，"); else -> ImeKeyAction.Text(value.take(1)) }
                val spec = ImeKeySpec("t9-$value", if (value.contains(' ')) value.substringAfter(' ') else value, action,
                    secondary = value.firstOrNull()?.takeIf { it.isDigit() }?.toString(), auxiliary = value == "⌫")
                row.addView(KeyCapView(context, spec).apply {
                    if (value == "⌫") bindT9Delete(this)
                    setOnClickListener { if (isAttachedToWindow && !listening && !processing) onAction(action) }
                    if (value == "中/EN") { tag = "ime-t9-language"; keyboardSwipe.bind(this) }
                }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                    val gap = (resources.displayMetrics.widthPixels * 8f / 1080f).toInt()
                    setMargins(gap, gap, gap, gap)
                })
            }
            keys.addView(row,LayoutParams(LayoutParams.MATCH_PARENT,0,1f))
        }
        t9Panel.addView(keys,LayoutParams(0,LayoutParams.MATCH_PARENT,1f))
    }
    private var t9DeleteActive=false
    private var cancelT9Delete: (() -> Unit)? = null
    private fun bindT9Delete(view:View){
        cancelT9Delete?.invoke()
        view.tag="ime-t9-delete"
        val handler=Handler(Looper.getMainLooper())
        var x=0f;var y=0f;var repeated=false;var swiped=false;var steps=0;var clear=false
        var activePointerId=MotionEvent.INVALID_POINTER_ID;var cancelled=false
        val repeat=object:Runnable {override fun run(){if(t9DeleteActive && !cancelled && view.isAttachedToWindow && view.isShown && !swiped && !clear && !listening && !processing){repeated=true;onAction(ImeKeyAction.Backspace);handler.postDelayed(this,policy.repeatIntervalMs)}}}
        fun cancelGesture(){cancelled=true;handler.removeCallbacks(repeat);if(swiped)onDeleteGesture(0,true,true);swiped=false;clear=false;steps=0;t9DeleteActive=false;activePointerId=MotionEvent.INVALID_POINTER_ID;view.parent?.requestDisallowInterceptTouchEvent(false);post{val pending=pendingT9;pendingT9=null;pending?.invoke()}}
        cancelT9Delete=::cancelGesture
        view.setOnTouchListener{_,event->
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN->{if(listening||processing)return@setOnTouchListener true;activePointerId=event.getPointerId(0);cancelled=false;x=event.x;y=event.y;repeated=false;swiped=false;clear=false;steps=0;t9DeleteActive=true;handler.postDelayed(repeat,uxPrefs.getInt("ime_hold_delay",500).coerceIn(200,1000).toLong());view.parent?.requestDisallowInterceptTouchEvent(true)}
                MotionEvent.ACTION_POINTER_DOWN->cancelGesture()
                MotionEvent.ACTION_POINTER_UP->{if(event.getPointerId(event.actionIndex)==activePointerId)cancelGesture()}
                MotionEvent.ACTION_MOVE->{
                    if(cancelled || !t9DeleteActive)return@setOnTouchListener true
                    val index=event.findPointerIndex(activePointerId)
                    if(index<0 || event.pointerCount>1){cancelGesture();return@setOnTouchListener true}
                    val dx=x-event.getX(index);val dy=y-event.getY(index)
                    if(dy>dp(48)&&dy>abs(dx)*1.3f){clear=true;handler.removeCallbacks(repeat)}
                    else if(dx>dp(38)&&dx>abs(dy)*1.3f){swiped=true;handler.removeCallbacks(repeat);steps=((dx-dp(24))/dp(20)).toInt().coerceIn(0,128);onDeleteGesture(steps,false,false)}
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{handler.removeCallbacks(repeat);t9DeleteActive=false
                    if(cancelled || event.actionMasked==MotionEvent.ACTION_CANCEL || event.pointerCount>1 || event.getPointerId(0)!=activePointerId)cancelGesture()
                    else if(clear || (y-event.y>dp(48)&&y-event.y>abs(event.x-x)*1.3f))onClearField() else if(swiped){if(!onDeleteGesture(steps,true,false))repeat(steps){onDeleteWord()}} else if(!repeated)view.performClick()
                    activePointerId=MotionEvent.INVALID_POINTER_ID
                    view.parent?.requestDisallowInterceptTouchEvent(false);post{val pending=pendingT9;pendingT9=null;pending?.invoke()}
                }
            };true
        }
    }
    private var policy = interactionPolicy
    private val inputStatus = TextView(context).apply { tag="ime-input-status"; visibility=GONE; setTextColor(palette.error); accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE }
    private val topSlot = FrameLayout(context)
    private val liveSuggestionStrip = HorizontalScrollView(context).apply { visibility=GONE; isHorizontalScrollBarEnabled=false; setBackgroundColor(palette.surface) }
    private val preeditBar = LinearLayout(context)
    private val preeditScroll = HorizontalScrollView(context)
    private val preeditLabel = label("", 15f)
    private val preeditClear = label("✕", 14f)
    private val preview = PreviewBubble(context)
    private val body = FrameLayout(context).apply { tag="ime-keyboard-body" }
    private val keyboardSwipe by lazy { ImeKeyboardSwipePicker(body, palette,
        { !listening && !processing && isShown }, { onAction(ImeKeyAction.Language) },
        { choice -> closePanels(); onKeyboardChoice(choice) }, onFeedback) }
    private val handControls = LinearLayout(context).apply {
        orientation=VERTICAL; gravity=Gravity.CENTER; visibility=GONE; tag="ime-onehand-controls"
        addView(label("⇄\n切换手位",12f).apply { gravity=Gravity.CENTER; maxLines=2; contentDescription="切换左手或右手"; setOnClickListener { saveForm(if(keyboardForm==ImeKeyboardForm.Right)ImeKeyboardForm.Left else ImeKeyboardForm.Right) } }, LayoutParams(-1,dp(64)))
        addView(label("↔\n退出单手",12f).apply { gravity=Gravity.CENTER; maxLines=2; contentDescription="退出单手模式"; setOnClickListener { saveForm(ImeKeyboardForm.Normal) } }, LayoutParams(-1,dp(64)))
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if(event.actionMasked==MotionEvent.ACTION_DOWN) {
            sideGesture.cancel()
            if(handControls.visibility==VISIBLE && (event.x < paddingLeft || event.x > width-paddingRight) && event.y >= body.top) {
                sideGesture.down(event.getPointerId(0),event.x,event.y,sideButton(event.y))
            }
        }
        if(sideGesture.active) {
            val clicked=sideGesture.event(event.actionMasked,event.getPointerId(event.actionIndex),event.x,event.y,sideButton(event.y))
            if(clicked!=null && !listening && !processing) handControls.getChildAt(clicked).performClick()
            return true
        }
        return super.dispatchTouchEvent(event)
    }
    private val sideGesture=ImeSideGesture(ViewConfiguration.get(context).scaledTouchSlop.toFloat())
    private fun sideButton(y:Float):Int {
        val localY=y-body.top-(body.height-dp(128))/2f
        return if(localY>=0 && localY<dp(128)) { if(localY<dp(64))0 else 1 } else -1
    }
    private fun positionHandControls() {
        handControls.translationX=if(keyboardForm==ImeKeyboardForm.Right)-paddingLeft.toFloat() else (width-paddingLeft-paddingRight).toFloat()
        val space=if(keyboardForm==ImeKeyboardForm.Right)paddingLeft else paddingRight
        if(space>0)handControls.layoutParams?.let { it.width=space; handControls.layoutParams=it }
    }
    private val toolsPanel = LinearLayout(context).apply { orientation = VERTICAL; visibility = GONE; isClickable = true; setBackgroundColor(palette.surface); tag = "ime-tools-panel" }
    private val grid = KeyGrid(context)
    private val letterInk=ImeHandwritingView(context,true){points->studioOwner?.recognizeInk(points)}
    private var inkPointer=false
    private val modeListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if(key=="ime_toolbar_order" || key=="ime_toolbar_hidden") {compactHeader?.refreshToolbar();bindHeaderVoice()}
        if(key=="ime_keyboard_form")setKeyboardForm(ImeKeyboardForm.entries.firstOrNull { it.name==uxPrefs.getString(key,"Normal") } ?: ImeKeyboardForm.Normal)
        if(key=="ime_letter_gesture_mode"||key=="ime_actor_glide") { grid.cancelTouch();inkPointer=false;letterInk.reset();studioCanvas?.reset();studioInkFrame.visibility=GONE }
    }
    override fun onAttachedToWindow(){super.onAttachedToWindow();uxPrefs.registerOnSharedPreferenceChangeListener(modeListener);compactHeader?.refreshToolbar();bindHeaderVoice()}
    override fun onDetachedFromWindow(){if(rendererDetached)cancelInteractions()else closeTransientUi();uxPrefs.unregisterOnSharedPreferenceChangeListener(modeListener);letterInk.reset();super.onDetachedFromWindow()}
    private var candidateExpanded = false
    private val candidateStrip = ImeCandidateStrip(context, palette, interfaceEnglish, onPreeditCursor={ if(!onPreeditCursor(it))onCommitRawPreedit() }) { expanded ->
        candidateExpanded = expanded
        updateGridAccessibility()
    }
    private val voiceSheet = LinearLayout(context)
    private val voiceMessage = label("", 16f)
    private var voiceErrorActive = false
    private val voiceError = label("", 13f).apply {
        tag = "ime-voice-error"
        visibility = GONE
        setTextColor(palette.error)
        setBackgroundColor(palette.surface)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val voiceWaveform = LevelView(context)
    private val voiceHint = label("", 13f)
    private val voiceCancel = label("取消 / Cancel", 15f)
    private var candidates = emptyList<Candidate>()
    private var candidatePreedit: String? = null
    private val uxPrefs = context.getSharedPreferences("openless_ime_ui",Context.MODE_PRIVATE)
    private var draftCursor = -1
    fun setDraftCursor(position: Int) { draftCursor=position; paintDraft(); if(!candidatePreedit.isNullOrEmpty())submitCandidates(candidates,candidatePreedit) }
    private fun paintDraft() {
        val raw=candidatePreedit.orEmpty()
        val pos=if(draftCursor<0)raw.codePointCount(0,raw.length)else draftCursor.coerceIn(0,raw.codePointCount(0,raw.length))
        val index=raw.offsetByCodePoints(0,pos)
        preeditLabel.text=raw.substring(0,index)+"│"+raw.substring(index)
    }
    private var english = interfaceEnglish
    private var symbolCategory = "常用"
    private var lastEnterLabel = "Enter"
    private var currentLayer = ImeKeyboardLayer.LETTERS
    private var currentLanguage = ImeTypingLanguage.ENGLISH
    private var currentLetterCase = ImeLetterCase.LOWER
    private var listening = false
    private var processing = false
    private var holdingVoice = false
    private var voiceCancelled = false
    private var lastLayout: List<List<ImeKeySpec>>? = null

    init {
        orientation = VERTICAL
        background = keyboardBackground()
        clipChildren = false
        clipToPadding = false

        addView(aiPanelFrame, LayoutParams(LayoutParams.MATCH_PARENT, dp(180)))
        topSlot.addView(header, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        preeditLabel.apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setTextColor(palette.accent)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(12), 0, dp(12), 0)
            tag = "ime-cand-preedit"
            isClickable = true
            isFocusable = true
            setOnTouchListener { _, event ->
                if(event.actionMasked==MotionEvent.ACTION_UP && !listening && !processing && !candidatePreedit.isNullOrEmpty()) {
                    val index=getOffsetForPosition(event.x,event.y).coerceIn(0,text.length)
                    val visible=text.take(index).toString().replace("│", "")
                    if(!onPreeditCursor(visible.codePointCount(0,visible.length)))onCommitRawPreedit()
                }
                true
            }
            setOnClickListener { if(!listening&&!processing && !onPreeditCursor(if(draftCursor<0)0 else (draftCursor+1).coerceAtMost(candidatePreedit.orEmpty().codePointCount(0,candidatePreedit.orEmpty().length))))onCommitRawPreedit() }
            setOnLongClickListener { if(!listening&&!processing)onCommitRawPreedit();true }
        }
        preeditScroll.apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(preeditLabel, ViewGroup.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
        preeditClear.apply {
            setTextColor(palette.secondaryText)
            tag = "ime-preedit-clear"
            contentDescription = if (english) "Clear pinyin" else "清除编码"
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (!listening && !processing) {
                    onFeedback()
                    onClearPreedit()
                }
            }
        }
        preeditBar.apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            isClickable = true
            visibility = GONE
            addView(preeditScroll, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            addView(preeditClear, LayoutParams(dp(42), LayoutParams.MATCH_PARENT))
        }
        topSlot.addView(preeditBar, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        topSlot.addView(liveSuggestionStrip, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {marginStart=dp(54)})
        topSlot.addView(symbolQuickRow, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        symbolQuickRow.setPadding(dp(12), 0, dp(12), 0)
        symbolQuickRow.setBackgroundColor(palette.surface)
        addView(topSlot, LayoutParams(LayoutParams.MATCH_PARENT, dp(54)))

        compactHeader = header as? ImeKeyboardHeader
        compactHeader?.onAi = { openTool("polish") }
        compactHeader?.onTranslation = { openTool("translation") }
        compactHeader?.onToolbarAction = onToolbarRoute ?: ::openTool
        bindHeaderVoice()
        compactHeader?.onTools = {
            if (!listening && !processing) {
                if (hasSubPanel() || candidateExpanded) closePanels() else {
                    compactHeader?.cancelInteractions();cancelT9Delete?.invoke();grid.cancelTouch(); candidateStrip.closeExpanded(); toolsPanel.visibility = VISIBLE
                    updateGridAccessibility()
                }
            }
        }
        val toolItems = ImeToolbarConfig.tools.map { (id, title) -> Triple(id, title, { (onToolbarRoute ?: ::openTool)(id) }) }
        val toolRows = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(18), dp(12), dp(18), dp(8)) }
        toolItems.chunked((toolItems.size + 1) / 2).forEach { items ->
            val row = LinearLayout(context)
            items.forEach { (id, title, action) ->
                row.addView(LinearLayout(context).apply {
                    orientation = VERTICAL; gravity = Gravity.CENTER
                    tag = "ime-toolbar-$id"; contentDescription = title; isFocusable = true
                    background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(palette.key) }
                    val icon = object : View(context) {
                        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                        override fun onDraw(canvas: Canvas) {
                            paint.color = palette.text
                            val size = minOf(width * .42f, height * .72f)
                            ImeIcons.tool(canvas, paint, id, width/2f, height/2f, size)
                        }
                    }
                    addView(icon, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
                    addView(label(if (id == "language") title else title.substringBefore(" /"), 11f).apply { setTextColor(palette.secondaryText) }, LayoutParams(LayoutParams.MATCH_PARENT, dp(24)))
                    setOnClickListener { if (!listening && !processing) { action() } }
                }, LayoutParams(dp(82), LayoutParams.MATCH_PARENT).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) })
            }
            toolRows.addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, 0, 1f))
        }
        toolsPanel.addView(HorizontalScrollView(context).apply {
            isFillViewport = false; isHorizontalScrollBarEnabled = true
            addView(toolRows, ViewGroup.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        candidateStrip.visibility = GONE
        topSlot.addView(candidateStrip, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {marginStart=dp(54)})
        addView(experimentActions, LayoutParams(LayoutParams.MATCH_PARENT, dp(32)))
        addView(studioControls, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        body.addView(grid, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        body.addView(letterInk, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        body.addView(t9Panel, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        body.addView(experimentHistory, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        body.addView(candidateStrip.expandedView, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        body.addView(studioInkFrame, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        body.addView(handControls, FrameLayout.LayoutParams(dp(60), LayoutParams.MATCH_PARENT))
        body.addView(toolsPanel, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        voiceSheet.apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setBackgroundColor(palette.surface)
            isClickable = true
            visibility = GONE
            addView(voiceMessage, LayoutParams(LayoutParams.MATCH_PARENT, dp(36)))
            addView(voiceWaveform, LayoutParams(dp(200), 0, 1f))
            addView(voiceHint, LayoutParams(LayoutParams.MATCH_PARENT, dp(30)))
            addView(voiceCancel.apply {
                setTextColor(palette.error)
                background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(palette.auxiliary)
                }
                setOnClickListener { grid.cancelTouch(); onVoiceEnd(true) }
            }, LayoutParams(dp(132), dp(38)).apply { topMargin = dp(4) })
        }
        body.addView(voiceSheet, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        body.addView(voiceError, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        body.clipChildren = false
        body.clipToPadding = false
        preview.visibility = GONE
        body.addView(preview, FrameLayout.LayoutParams(dp(54), dp(64)))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        // No bottom-left navigation key; hide remains in the top toolbar.
        floatingOffset=uxPrefs.getInt("ime_floating_x",50)/100f
        floatingTop=dp(uxPrefs.getInt("ime_floating_y",0))
        setKeyboardForm(ImeKeyboardForm.entries.firstOrNull {it.name==uxPrefs.getString("ime_keyboard_form","Normal")} ?: ImeKeyboardForm.Normal)
    }

    private fun openEmojiPanel() {
        if (listening || processing) return
        grid.cancelTouch(); candidateStrip.closeExpanded()
        body.findViewWithTag<View>("ime-kaomoji-panel")?.let { body.removeView(it) }
        val panel = ImeKaomojiPanel(context, palette, { value -> if (!listening && !processing) onLiteral(value) else false }, close = {
            body.findViewWithTag<View>("ime-kaomoji-panel")?.let { body.removeView(it) }
            topSlot.visibility = VISIBLE
            candidateStrip.visibility = if(candidates.isNotEmpty() || !candidatePreedit.isNullOrEmpty()) VISIBLE else GONE
            updateGridAccessibility()
        }).apply { tag = "ime-kaomoji-panel" }
        candidateStrip.visibility = GONE
        compactHeader?.visibility = VISIBLE
        body.addView(panel, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        updateGridAccessibility()
    }

    fun applyInteractionPolicy(policy: ImeInteractionPolicy) {
        if (policy == this.policy) return
        grid.cancelTouch()
        this.policy = policy
    }

    fun renderKeyboard(
        layer: ImeKeyboardLayer,
        language: ImeTypingLanguage,
        letterCase: ImeLetterCase,
        enterLabel: String,
        englishUi: Boolean,
    ) {
        english = englishUi
        val desiredForm=ImeKeyboardForm.entries.firstOrNull{it.name==uxPrefs.getString("ime_keyboard_form","Normal")} ?: ImeKeyboardForm.Normal
        if(desiredForm!=keyboardForm && !grid.pointerIsActive())setKeyboardForm(desiredForm)
        val pageVisible=layer!=ImeKeyboardLayer.LETTERS
        if(pageVisible!=symbolsVisible){symbolsVisible=pageVisible;if(pageVisible){val owner=studioOwner;owner?.symbolLayout("page"){rows->post{if(studioOwner===owner){pageSymbols=rows;paintPageSymbols()}}}};paintPageSymbols()}
        currentLanguage = language
        currentLetterCase = letterCase
        preeditClear.contentDescription = if (english) "Clear pinyin" else "清除编码"
        currentLayer = layer
        lastEnterLabel = enterLabel
        val baseLayout = if (layer == ImeKeyboardLayer.SYMBOLS) ImeKeyboardLayouts.symbolPage(symbolCategory) else ImeKeyboardLayouts.rows(layer, language, letterCase, enterLabel)
        val layout = if(layer==ImeKeyboardLayer.LETTERS && uxPrefs.getBoolean("ime_number_row",false)) listOf("1234567890".mapIndexed { i,c -> ImeKeySpec("top_number_$i",c.toString(),ImeKeyAction.Text(c.toString())) })+baseLayout else baseLayout
        if (layout != lastLayout) {
            lastLayout = layout
            grid.setKeys(layout, layer == ImeKeyboardLayer.LETTERS)
        } else {
            grid.refreshKeyVisuals()
        }
        if (symbolsVisible) candidateStrip.closeExpanded()
        updateGridAccessibility()
        if (candidates.isEmpty() && candidatePreedit.isNullOrEmpty()) {
            candidateStrip.setEmptyHint("")
        }
    }

    fun submitCandidates(items: List<Candidate>, preedit: String?, statusHint: String? = null) {
        if(inputStatus.parent==null) addView(inputStatus,0,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
        val problem=statusHint?.takeIf{hint->listOf("未知","未完成","不可用","未确认","不再支持","繁忙","失败").any{it in hint}}
        // Status is not a candidate. Keep recovery feedback separate from the toolbar.
        inputStatus.text=if(problem!=null) if(english) "Input unavailable" else "输入暂不可用" else ""
        inputStatus.contentDescription=problem
        inputStatus.visibility=if(problem!=null)VISIBLE else GONE
        candidates = items
        candidatePreedit = preedit
        val hasPreedit = !preedit.isNullOrEmpty()
        preeditBar.visibility = GONE
        if (hasPreedit) {
            paintDraft()
            preeditLabel.contentDescription = preedit
            preeditScroll.post {
                if(draftCursor<0)preeditScroll.fullScroll(View.FOCUS_RIGHT)
                else preeditScroll.smoothScrollTo((preeditLabel.paint.measureText(candidatePreedit.orEmpty().take(draftCursor))-preeditScroll.width/2).toInt().coerceAtLeast(0),0)
            }
        }
        candidateStrip.submit(
            items.map { ImeCandidateStrip.Item(it.label, it.select, it.forget) },
            preedit = if(hasPreedit)preeditLabel.text else null,
            emptyHint = "",
        )
        candidateStrip.visibility = if (!coversCandidates() && (quickChipVisible || items.isNotEmpty() || hasPreedit)) VISIBLE else GONE
        compactHeader?.setCandidatesActive(candidateStrip.visibility == VISIBLE)
        candidateStrip.setBlocked(listening || processing)
    }

    private var quickChipVisible=false
    fun setClipboardSuggestion(label: String?, onPaste: () -> Unit, onDismiss: () -> Unit) {
        quickChipVisible=!label.isNullOrBlank()
        candidateStrip.setQuickChip(label, onPaste, onDismiss)
        if (!coversCandidates()) candidateStrip.visibility = if(quickChipVisible || candidates.isNotEmpty() || !candidatePreedit.isNullOrEmpty()) VISIBLE else GONE
        compactHeader?.setCandidatesActive(candidateStrip.visibility==VISIBLE)
    }

    fun renderVoice(message: String, recording: Boolean, busy: Boolean, level: Float? = null, cancellable: Boolean = recording || busy, error: Boolean = voiceErrorActive) {
        listening = recording
        processing = busy
        voiceCancel.isEnabled = cancellable
        voiceCancel.alpha = if (cancellable) 1f else 0.4f
        voiceCancel.text = if (english) "Cancel" else "取消"
        voiceMessage.text = message
        voiceErrorActive = error
        voiceError.text = if (error) message else ""
        voiceError.visibility = if (error && !recording && !busy && !holdingVoice && message.isNotBlank()) VISIBLE else GONE
        if (recording || busy) toolsPanel.visibility = GONE
        voiceSheet.visibility = if (holdingVoice || recording || busy) VISIBLE else GONE
        voiceHint.text = when {
            holdingVoice && voiceCancelled -> if (english) "Release to cancel" else "松开取消"
            recording && !holdingVoice -> if (english) "Tap the voice capsule to finish" else "点击顶部语音胶囊结束"
            else -> ""
        }
        voiceHint.visibility = if(voiceHint.text.isNotEmpty()) VISIBLE else GONE
        voiceHint.setTextColor(if (voiceCancelled) palette.error else palette.secondaryText)
        if (level != null) voiceWaveform.push(if (recording && level.isFinite()) level.coerceIn(0f, 1f) else 0f)
        if (!recording) voiceWaveform.clear()
        candidateStrip.setBlocked(recording || busy)
        updateGridAccessibility()
    }

    fun cancelInteractions() {
        sideGesture.cancel()
        compactHeader?.cancelInteractions()
        cancelT9Delete?.invoke()
        grid.cancelTouch()
        candidateStrip.cancelInteractions()
    }

    fun closeTransientUi() {
        closePanels()
        candidateStrip.cancelInteractions()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        // Can be called from View's constructor before the grid is initialized.
        if (visibility != VISIBLE && childCount > 0) cancelInteractions()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) { sideGesture.cancel();compactHeader?.cancelInteractions(); cancelT9Delete?.invoke(); grid.cancelTouch() }
    }

    private fun updateGridAccessibility() {
        // Symbol shortcuts occupy the whole top slot. They must not cover the
        // shared back arrow while an emoji/tools/local panel is open.
        symbolQuickRow.visibility = if (symbolsVisible && !hasSubPanel()) VISIBLE else GONE
        compactHeader?.setPanelExpanded(hasSubPanel() || candidateExpanded)
        candidateStrip.visibility=if(!coversCandidates() && (quickChipVisible || candidates.isNotEmpty() || !candidatePreedit.isNullOrEmpty()))VISIBLE else GONE
        compactHeader?.setCandidatesActive(candidateStrip.visibility==VISIBLE)
        val coversKeys = toolsPanel.visibility==VISIBLE || (localPanel!=null && localPanel !is ImeDockedPositionEditor) || body.findViewWithTag<View>("ime-kaomoji-panel")!=null || studioInkFrame.visibility==VISIBLE || experimentHistory.visibility==VISIBLE
        // Never leave key pixels behind a scrollable replacement page. INVISIBLE
        // preserves geometry, unlike GONE, and the body supplies an opaque fallback.
        val hidden = candidateExpanded || coversKeys || localPanel is ImeDockedPositionEditor || holdingVoice || listening || processing
        val replacement = candidateExpanded || coversKeys
        body.setBackgroundColor(if (replacement) palette.surface else Color.TRANSPARENT)
        // Voice hold still owns its original pointer stream; its opaque voice
        // sheet covers keys without cancelling that stream via visibility.
        grid.visibility = if (replacement) INVISIBLE else VISIBLE
        t9Panel.alpha = if (replacement) 0f else 1f
        t9Panel.importantForAccessibility = if (hidden) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else IMPORTANT_FOR_ACCESSIBILITY_AUTO
        letterInk.visibility = if (replacement) INVISIBLE else VISIBLE
        if (hidden) preview.visibility=GONE
        grid.importantForAccessibility = if (hidden) {
            IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        } else IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    private fun label(value: String, size: Float) = TextView(context).apply {
        text = value
        textSize = size
        typeface=displayTypeface()
        gravity = Gravity.CENTER
        setTextColor(palette.text)
        includeFontPadding = false
        maxLines = 1
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun dpf(value: Float) = value * resources.displayMetrics.density

    private inner class PreviewBubble(context: Context) : View(context) {
        private var glyph: String = ""
        private var accentHighlight: Boolean = false
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        private val rect = RectF()
        private val outline = Path()

        init {
            isClickable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            elevation = 20f
        }

        fun show(value: String, accented: Boolean) {
            glyph = value
            accentHighlight = accented
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val scale = (this@ImeTypingPanel.width / 1080f).coerceAtLeast(0.1f)
            val radius = kotlin.math.round(24f * scale)
            val pad = 0.5f
            val topHeight = minOf(98f * scale, height * 0.72f)
            rect.set(pad, pad, width - pad, topHeight)
            outline.reset()
            // One continuous outline: no stroked seam across the bubble/neck join.
            val neck = (width - 36f * scale).coerceAtLeast(width * 0.4f) / 2f
            outline.moveTo(radius, pad)
            outline.lineTo(width - radius, pad)
            outline.quadTo(width - pad, pad, width - pad, radius)
            outline.lineTo(width - pad, topHeight - radius)
            outline.quadTo(width - pad, topHeight, width - radius, topHeight)
            outline.cubicTo(width - neck, topHeight, width - neck, topHeight + 12f * scale, width - neck, height - pad)
            outline.lineTo(neck, height - pad)
            outline.cubicTo(neck, topHeight + 12f * scale, neck, topHeight, radius, topHeight)
            outline.quadTo(pad, topHeight, pad, topHeight - radius)
            outline.lineTo(pad, radius)
            outline.quadTo(pad, pad, radius, pad)
            outline.close()
            bgPaint.color = if (accentHighlight) { if (palette.dark) 0xFF2C2C2C.toInt() else 0xFF4C4C4C.toInt() }
                else if (palette.dark) 0xFF535353.toInt() else palette.key
            canvas.drawPath(outline, bgPaint)
            borderPaint.color = palette.separator
            borderPaint.strokeWidth = 1f
            canvas.drawPath(outline, borderPaint)

            textPaint.typeface=displayTypeface()
            textPaint.color = if (accentHighlight) Color.WHITE else palette.text
            textPaint.textSize = when {
                glyph.length > 1 -> 44f
                glyph.firstOrNull()?.isLowerCase() == true -> 86f
                glyph.firstOrNull()?.isDigit() == true -> 72f
                else -> 82f
            } * scale
            val fm = textPaint.fontMetrics
            val baseline = topHeight / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(glyph, width / 2f, baseline, textPaint)
        }
    }

    /** Canvas-drawn keycap extending TextView for accessibility and exact glyph centering. */
    private inner class KeyCapView(context: Context, var spec: ImeKeySpec) : TextView(context) {
        var cursorSlideActive = false
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }
        var activeOverride: String? = null
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f }
        private val primaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
        }
        private val secondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.RIGHT
        }
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val rect = RectF()
        private val path = Path()

        init {
            setWillNotDraw(false)
            isFocusable = true
            isClickable = true
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            syncMetadata()
        }

        fun updateSpec(next: ImeKeySpec) {
            spec = next
            activeOverride = null
            syncMetadata()
            invalidate()
        }

        fun syncMetadata() {
            tag = "ime-key-${spec.id}"
            text = when {
                spec.action == ImeKeyAction.Space && !english -> "空格"
                else -> spec.label
            }
            contentDescription = accessibilityLabel(spec)
        }

        override fun setPressed(pressed: Boolean) {
            val changed = isPressed != pressed
            super.setPressed(pressed)
            if (changed) invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val categoryIndex = spec.id.removePrefix("symbol_category_").toIntOrNull()
            if (spec.id.startsWith("symbol_category_") && categoryIndex != null) {
                if (ImeKeyboardLayouts.symbolCategories.getOrNull(categoryIndex) == symbolCategory) {
                    fillPaint.color = palette.separator
                    canvas.drawCircle(w/2f, h/2f, minOf(w,h)*.46f, fillPaint)
                }
                primaryPaint.color = palette.secondaryText
                primaryPaint.typeface = displayTypeface()
                primaryPaint.textSize = minOf(w*.48f, h*.48f)
                canvas.drawText(spec.label, w/2f, h/2f-(primaryPaint.fontMetrics.ascent+primaryPaint.fontMetrics.descent)/2f, primaryPaint)
                return
            }
            val isReturnToLetters = spec.id == "mode_numbers" && currentLayer != ImeKeyboardLayer.LETTERS
            val isEnter = isReturnToLetters || (spec.action == ImeKeyAction.Enter && spec.label.lowercase() !in setOf("换行", "回车", "return", "enter", "↵"))
            val isFunction = spec.auxiliary || spec.action == ImeKeyAction.Enter
            val isShiftActive = spec.action == ImeKeyAction.Shift && currentLetterCase != ImeLetterCase.LOWER
            val designScale = minOf(grid.width / 1080f, grid.height / 628f).coerceAtLeast(0.1f)
            val radius = palette.keyRadius(grid.width.toFloat(), grid.height.toFloat())
            val shadowHeight = 3f

            shadowPaint.color = palette.shadow(isFunction, isEnter)
            rect.set(0f, shadowHeight, w, h)
            canvas.drawRoundRect(rect, radius, radius, shadowPaint)

            val normalColor = when {
                isEnter -> palette.accent
                isShiftActive -> palette.key
                isFunction -> palette.auxiliary
                else -> palette.key
            }
            fillPaint.color = when {
                isPressed && (isEnter || isFunction) -> palette.key
                isPressed -> palette.pressed
                else -> normalColor
            }
            rect.set(0f, 0f, w, (h - shadowHeight).coerceAtLeast(1f))
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
            borderPaint.color = palette.border(isFunction && !isEnter)
            rect.inset(0.5f, 0.5f)
            canvas.drawRoundRect(rect, radius, radius, borderPaint)

            val cx = w / 2f
            val cy = rect.centerY()

            if (spec.id == "numeric_emoji") {
                iconPaint.color = palette.text
                ImeIcons.smile(canvas, iconPaint, cx, cy, minOf(w,h)*.55f)
                return
            }
            when (spec.action) {
                ImeKeyAction.Backspace -> {
                    drawBackspaceIcon(canvas, cx, cy, minOf(w, h))
                    return
                }
                ImeKeyAction.Shift -> {
                    drawShiftIcon(canvas, cx, cy, minOf(w, h))
                    return
                }
                ImeKeyAction.Language -> {
                    drawLanguageBadge(canvas, cx, cy, w, h)
                    return
                }
                ImeKeyAction.Space -> if (!cursorSlideActive && activeOverride == null) {
                    iconPaint.color = palette.secondaryText
                    ImeIcons.microphone(canvas, iconPaint, cx, cy, minOf(w * .16f, h * .34f))
                    return
                }
                else -> Unit
            }

            val displayText = when {
                cursorSlideActive && spec.action == ImeKeyAction.Space -> if (english) "◀ Cursor ▶" else "◀ 移动光标 ▶"
                activeOverride != null -> activeOverride!!
                spec.action == ImeKeyAction.Space -> "♩"
                else -> spec.label
            }

            val secondary = if (activeOverride == null && uxPrefs.getBoolean("ime_secondary_preview", OpenLessAndroidPreferences.DEFAULT_SECONDARY_KEY_LABELS)) spec.secondary else null
            if (secondary != null && h >= dpf(28f)) {
                secondaryPaint.color = palette.secondaryLabel
                secondaryPaint.textSize = 28f * designScale
                val sfm = secondaryPaint.fontMetrics
                canvas.drawText(secondary, w - dpf(4.5f), dpf(2.8f) - sfm.ascent, secondaryPaint)
            }

            primaryPaint.color = when {
                isEnter && !isPressed -> if (palette.dark) Color.BLACK else Color.WHITE
                spec.action == ImeKeyAction.Space -> if (cursorSlideActive) palette.accent else palette.secondaryText
                else -> palette.text
            }
            primaryPaint.typeface = displayTypeface()
            secondaryPaint.typeface = displayTypeface()
            val isSingleChar = displayText.length == 1 && !spec.auxiliary && spec.action !is ImeKeyAction.Space
            val baseSize = when {
                isSingleChar -> 56f * designScale
                else -> 44f * designScale
            }.coerceAtLeast(dpf(10.5f))
            primaryPaint.textSize = baseSize

            val maxTextWidth = (w - dpf(8f)).coerceAtLeast(dpf(10f))
            val measured = primaryPaint.measureText(displayText)
            if (measured > maxTextWidth && measured > 0f) {
                primaryPaint.textSize = (baseSize * (maxTextWidth / measured)).coerceAtLeast(dpf(9.5f))
            }

            val fm = primaryPaint.fontMetrics
            val opticalShift = if (secondary != null) dpf(2.2f) else 0f
            val baseline = cy + opticalShift - (fm.ascent + fm.descent) / 2f
            canvas.drawText(displayText, cx, baseline, primaryPaint)
        }

        private fun drawBackspaceIcon(canvas: Canvas, cx: Float, cy: Float, side: Float) {
            val scale = (side * 0.22f).coerceIn(dpf(7f), dpf(11.5f))
            iconPaint.color = palette.text
            iconPaint.style = Paint.Style.STROKE
            iconPaint.strokeWidth = dpf(1.8f)
            path.reset()
            path.moveTo(cx - scale * 1.15f, cy)
            path.lineTo(cx - scale * 0.45f, cy - scale * 0.78f)
            path.lineTo(cx + scale * 1.15f, cy - scale * 0.78f)
            path.lineTo(cx + scale * 1.15f, cy + scale * 0.78f)
            path.lineTo(cx - scale * 0.45f, cy + scale * 0.78f)
            path.close()
            canvas.drawPath(path, iconPaint)

            val xOff = scale * 0.34f
            val xCenter = cx + scale * 0.30f
            canvas.drawLine(xCenter - xOff, cy - xOff, xCenter + xOff, cy + xOff, iconPaint)
            canvas.drawLine(xCenter + xOff, cy - xOff, xCenter - xOff, cy + xOff, iconPaint)
        }

        private fun drawShiftIcon(canvas: Canvas, cx: Float, cy: Float, side: Float) {
            val s = (side * 0.21f).coerceIn(dpf(7f), dpf(11f))
            val filled = currentLetterCase != ImeLetterCase.LOWER
            val caps = currentLetterCase == ImeLetterCase.CAPS_LOCK
            val yOffset = if (caps) -dpf(1.8f) else 0f
            val center = cy + yOffset
            path.reset()
            path.moveTo(cx, center - s * 1.05f)
            path.lineTo(cx + s * 1.05f, center + s * 0.05f)
            path.lineTo(cx + s * 0.48f, center + s * 0.05f)
            path.lineTo(cx + s * 0.48f, center + s * 0.88f)
            path.lineTo(cx - s * 0.48f, center + s * 0.88f)
            path.lineTo(cx - s * 0.48f, center + s * 0.05f)
            path.lineTo(cx - s * 1.05f, center + s * 0.05f)
            path.close()
            iconPaint.color = if (filled) palette.accent else palette.text
            iconPaint.style = if (filled) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
            iconPaint.strokeWidth = dpf(1.7f)
            canvas.drawPath(path, iconPaint)
            if (caps) {
                iconPaint.style = Paint.Style.STROKE
                iconPaint.strokeWidth = dpf(2.2f)
                canvas.drawLine(cx - s * 0.65f, center + s * 1.32f, cx + s * 0.65f, center + s * 1.32f, iconPaint)
            }
        }

        private fun drawLanguageBadge(canvas: Canvas, cx: Float, cy: Float, w: Float, h: Float) {
            val pinyin = currentLanguage == ImeTypingLanguage.PINYIN
            val main = if (pinyin) "中" else "英"
            val sub = if (pinyin) "/英" else "/中"
            val mainSize = minOf(dpf(15.5f), h * 0.36f, w * 0.36f).coerceAtLeast(dpf(10.5f))
            val subSize = (mainSize * 0.72f).coerceAtLeast(dpf(8.5f))

            primaryPaint.textAlign = Paint.Align.LEFT
            primaryPaint.typeface = displayTypeface(true)
            primaryPaint.color = palette.text
            primaryPaint.textSize = mainSize
            val mainW = primaryPaint.measureText(main)

            secondaryPaint.textAlign = Paint.Align.LEFT
            secondaryPaint.alpha = 255
            secondaryPaint.color = palette.secondaryText
            secondaryPaint.textSize = subSize
            val subW = secondaryPaint.measureText(sub)

            val totalW = mainW + subW
            val startX = cx - totalW / 2f
            val fm = primaryPaint.fontMetrics
            val baseline = cy - (fm.ascent + fm.descent) / 2f
            canvas.drawText(main, startX, baseline, primaryPaint)
            canvas.drawText(sub, startX + mainW, baseline, secondaryPaint)

            primaryPaint.textAlign = Paint.Align.CENTER
            secondaryPaint.textAlign = Paint.Align.RIGHT
        }

        private fun blendPressed(color: Int): Int {
            val r = ((Color.red(color) * 85) / 100).coerceIn(0, 255)
            val g = ((Color.green(color) * 85) / 100).coerceIn(0, 255)
            val b = ((Color.blue(color) * 85) / 100).coerceIn(0, 255)
            return Color.argb(255, r, g, b)
        }
    }

    private fun accessibilityLabel(spec: ImeKeySpec): String = if (spec.id.startsWith("symbol_category_")) {
        "符号分类：" + ImeKeyboardLayouts.symbolCategories.getOrNull(spec.id.removePrefix("symbol_category_").toIntOrNull() ?: -1).orEmpty()
    } else when (spec.action) {
        ImeKeyAction.Backspace -> if (english) "Backspace" else "退格"
        ImeKeyAction.Shift -> if (spec.label == "⇪") {
            if (english) "Caps lock" else "大写锁定"
        } else if (english) "Shift" else "大小写"
        ImeKeyAction.Space -> if (english) "Space, hold to speak" else "空格，按住说话"
        ImeKeyAction.Language -> if (english) "Switch language; hold and slide up to choose keyboard" else "切换中英文；长按上滑选择键盘"
        else -> spec.label
    }

    /** Owns key hit testing, multi-touch rollover, swipe gestures, and repeat timers. */
    private inner class KeyGrid(context: Context) : ViewGroup(context) {
        private val handler = Handler(Looper.getMainLooper())
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private var rows = emptyList<List<ImeKeySpec>>()
        private val keys = linkedMapOf<KeyCapView, ImeKeySpec>()
        private fun specOf(view: KeyCapView?): ImeKeySpec? = if (view == null) null else keys[view]
        private var insetSecondRow = false
        private var pressed: KeyCapView? = null
        private var downX = 0f
        private var downY = 0f
        private var choices = emptyList<String>()
        private var choiceIndex = 0
        private val choiceBubble = LinearLayout(context).apply { orientation=LinearLayout.HORIZONTAL; tag="ime-long-press-choices"; visibility=GONE; elevation=dpf(12f); setBackgroundColor(palette.surface) }
        private var longPressed = false
        private var swipeUpSecondary = false
        private var cursorSliding = false
        private var cursorAnchorX = 0f
        private var backspaceSwiping = false
        private var deleteGestureHandled = false
        private var deleteSteps = -1
        private var deleteRecall = false
        private var repeating = false
        private var pointerActive = false
        private var voiceRejected = false
        private var activePointer = -1
        private val letterTrace = mutableListOf<Pair<Float, Float>>()
        private var traceOverflow = false
        private fun normalizedLetter(x: Float, y: Float): Pair<Float, Float>? {
            if (!collectLetterTrace()) return null
            val key = hit(x, y) ?: return null
            val value = (specOf(key)?.action as? ImeKeyAction.Text)?.value?.lowercase() ?: return null
            if (value.length != 1 || key.width <= 0 || key.height <= 0) return null
            val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
            val row = rows.indexOfFirst { it.contains(value) }; if (row < 0) return null
            val col = rows[row].indexOf(value)
            val baseX = listOf(0.05f, 0.10f, 0.20f)[row] + col * 0.1f
            val baseY = listOf(0.17f, 0.50f, 0.83f)[row]
            return Pair((baseX + (x-key.left-key.width/2f)/key.width*0.1f).coerceIn(0f,1f),
                (baseY + (y-key.top-key.height/2f)/key.height*0.33f).coerceIn(0f,1f))
        }
        private fun trace(x: Float, y: Float) {
            val point = normalizedLetter(x,y) ?: return
            if (letterTrace.size == 256) { traceOverflow = true; return }
            letterTrace.add(point)
        }
        private val repeat = object : Runnable {
            override fun run() {
                if (pointerActive && specOf(pressed)?.action == ImeKeyAction.Backspace && !backspaceSwiping && isAttachedToWindow && isShown && !listening && !processing) {
                    repeating = true
                    onAction(ImeKeyAction.Backspace)
                    onFeedback()
                    handler.postDelayed(this, policy.repeatIntervalMs)
                }
            }
        }
        private val hold = Runnable {
            val spec = specOf(pressed)
            if (pointerActive && spec?.action == ImeKeyAction.Space && !cursorSliding && isAttachedToWindow && isShown) {
                longPressed = true
                holdingVoice = true
                voiceRejected = !onVoiceStart()
                if (voiceRejected) {
                    holdingVoice = false
                    android.widget.Toast.makeText(context, voiceMessage.text, android.widget.Toast.LENGTH_SHORT).show()
                }
                renderVoice(voiceMessage.text.toString(), listening, processing)
            } else if (pointerActive && spec?.secondary != null && !swipeUpSecondary && isAttachedToWindow && isShown) {
                longPressed = true
                choices = ImeLetterTouchPolicy.alternatives((spec.action as? ImeKeyAction.Text)?.value ?: spec.label, spec.secondary)
                choiceIndex=0
                showChoicesBubble()
                onFeedback()
            }
        }

        init {
            clipChildren = false
            clipToPadding = false
        }

        fun refreshKeyVisuals() {
            for (i in 0 until childCount) {
                (getChildAt(i) as? KeyCapView)?.apply {
                    syncMetadata()
                    invalidate()
                }
            }
        }

        fun setKeys(layout: List<List<ImeKeySpec>>, inset: Boolean) {
            val sameGeometry = insetSecondRow == inset &&
                rows.map { row -> row.map { it.id to it.weight } } == layout.map { row -> row.map { it.id to it.weight } }
            if (sameGeometry && childCount == layout.sumOf { it.size }) {
                rows = layout
                layout.flatten().forEachIndexed { index, spec ->
                    val key = getChildAt(index) as KeyCapView
                    keys[key] = spec
                    val preserveSecondary = key === pressed && (longPressed || swipeUpSecondary) && spec.secondary != null
                    key.updateSpec(spec)
                    if (preserveSecondary) key.activeOverride = choices.getOrNull(choiceIndex) ?: spec.secondary
                }
                if (pressed != null && !longPressed && !swipeUpSecondary) showPreview(pressed)
                return
            }
            cancelTouch()
            removeAllViews()
            keys.clear()
            rows = layout
            insetSecondRow = inset
            layout.flatten().forEach { spec ->
                val key = KeyCapView(context, spec).apply {
                    setOnClickListener {
                        if (!listening && !processing) keys[this]?.let {
                            completeKey(it, false, normalizedLetter(left + width / 2f, top + height / 2f), emptyList())
                        }
                    }
                }
                keys[key] = spec
                addView(key)
            }
        }

        private fun rowDesignHeights(): List<Int> = if (rows.size == 4) listOf(156, 158, 158, 156) else List(rows.size) { 156 }
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val height = MeasureSpec.getSize(heightMeasureSpec)
            val heights = rowDesignHeights()
            val verticalScale = height.toFloat() / heights.sum().coerceAtLeast(1)
            val usableWidth = width - (90f * width / 1080f).toInt() - if(keyboardForm==ImeKeyboardForm.Split)width/7 else 0
            var index = 0
            rows.forEachIndexed { rowIndex, row ->
                val unit = usableWidth.toFloat() / (row.sumOf { it.weight.toDouble() }.toFloat() + if (insetSecondRow && rowIndex == 1) 1f else 0f)
                row.forEach { spec ->
                    val key = getChildAt(index++)
                    val keyWidth = (unit * spec.weight - 15f * usableWidth / 1080f).toInt().coerceAtLeast(1)
                    val keyHeight = ((heights[rowIndex] - 28f) * verticalScale).toInt().coerceAtLeast(1)
                    key.measure(
                        MeasureSpec.makeMeasureSpec(keyWidth, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(keyHeight, MeasureSpec.EXACTLY),
                    )
                }
            }
            setMeasuredDimension(width, height)
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            // Candidate updates and editor acknowledgements may relayout the grid
            // while a finger is held. They must not revoke repeat/voice/cursor ownership.
            val heights = rowDesignHeights()
            val verticalScale = height.toFloat() / heights.sum().coerceAtLeast(1)
            val splitGap=if(keyboardForm==ImeKeyboardForm.Split)width/7 else 0
            val edgeInset = (45f * width / 1080f).toInt()
            val usableWidth=width-splitGap-2*edgeInset
            var index = 0
            rows.forEachIndexed { rowIndex, row ->
                val inset = insetSecondRow && rowIndex == 1
                val unit = usableWidth.toFloat() / (row.sumOf { it.weight.toDouble() }.toFloat() + if (inset) 1f else 0f)
                var x = edgeInset + if (inset) unit / 2 else 0f
                row.forEachIndexed { column,spec ->
                    if(column==row.size/2)x+=splitGap
                    val key = getChildAt(index++)
                    val keyLeft = (x + 7f * usableWidth / 1080f).toInt()
                    val keyTop = ((heights.take(rowIndex).sum() + if (rowIndex == 0) 12 else 14) * verticalScale).toInt()
                    key.layout(keyLeft, keyTop, keyLeft + key.measuredWidth, keyTop + key.measuredHeight)
                    x += unit * spec.weight
                }
            }
        }

        override fun onInterceptTouchEvent(event: MotionEvent) = true

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (keyboardSwipe.tracking) return keyboardSwipe.touch(this, event)
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                val key = hit(event.x, event.y)
                if (specOf(key)?.action == ImeKeyAction.Language && key != null) {
                    cancelTouch()
                    return keyboardSwipe.touch(key, event)
                }
            }
            val mode=if(studioOwner!=null)ImeLetterGestureMode.read(uxPrefs)else ImeLetterGestureMode.NormalTap
            if(mode==ImeLetterGestureMode.OverlayHandwriting && studioOwner?.handwritingEnabled==true && studioOwner?.blocked==false) {
                if(event.actionMasked==MotionEvent.ACTION_DOWN){val action=specOf(hit(event.x,event.y))?.action;inkPointer=action is ImeKeyAction.Text && action.value.length==1 && action.value[0].isLetter()}
                if(inkPointer){val handled=letterInk.feed(event);if(event.actionMasked==MotionEvent.ACTION_UP||event.actionMasked==MotionEvent.ACTION_CANCEL||event.actionMasked==MotionEvent.ACTION_POINTER_DOWN)inkPointer=false;return handled}
            }
            if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                cancelTouch()
                return true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelTouch()
                    if (listening || processing) return true
                    beginPointer(event.getPointerId(0), event.x, event.y)
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (listening || processing || holdingVoice) { cancelTouch(); return true }
                    val newIndex = event.actionIndex
                    val newPointerId = event.getPointerId(newIndex)
                    val newX = event.getX(newIndex)
                    val newY = event.getY(newIndex)
                    val prevSpec = specOf(pressed)
                    val prevCanRollover = pointerActive && !cursorSliding && !backspaceSwiping && !repeating &&
                        !voiceRejected && prevSpec != null && prevSpec.action is ImeKeyAction.Text
                    if (prevCanRollover) {
                        // Complete the previous pointer BEFORE replacing its geometry/state.
                        // Its eventual POINTER_UP is ignored because activePointer now belongs
                        // to the new finger. Rollover is a tap, never a glide submission.
                        val previousIndex = event.findPointerIndex(activePointer)
                        val previousX = if (previousIndex >= 0) event.getX(previousIndex) else downX
                        val previousY = if (previousIndex >= 0) event.getY(previousIndex) else downY
                        completeActivePointer(previousX, previousY, rollover = true)
                        beginPointer(newPointerId, newX, newY)
                    } else {
                        cancelTouch()
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!pointerActive) return true
                    val index = event.findPointerIndex(activePointer)
                    if (index < 0) return true
                    val x = event.getX(index)
                    val y = event.getY(index)
                    val spec = specOf(pressed)
                    if (spec?.action is ImeKeyAction.Text && !swipeUpSecondary && !longPressed) trace(x,y)

                    if (holdingVoice) {
                        voiceCancelled = downY - y > dp(48)
                        renderVoice(voiceMessage.text.toString(), listening, processing)
                    } else if (spec?.action == ImeKeyAction.Space) {
                        val dx = x - downX
                        val dy = y - downY
                        if (!cursorSliding && !longPressed && abs(dx) > maxOf(touchSlop * 1.4f, dpf(14f)) && abs(dx) > abs(dy) * 1.2f) {
                            handler.removeCallbacks(hold)
                            cursorSliding = true
                            cursorAnchorX = downX
                            pressed?.cursorSlideActive = true
                        }
                        if (cursorSliding) {
                            val step = dpf(14f).coerceAtLeast(1f)
                            while (x - cursorAnchorX >= step) {
                                cursorAnchorX += step
                                onCursorMove(1)
                                onFeedback()
                            }
                            while (cursorAnchorX - x >= step) {
                                cursorAnchorX -= step
                                onCursorMove(-1)
                                onFeedback()
                            }
                        }
                    } else if (spec?.action == ImeKeyAction.Backspace) {
                        val dx = x - downX
                        val dy = y - downY
                        if (!backspaceSwiping && -dy > dpf(48f) && abs(dy) > abs(dx) * 1.3f) { handler.removeCallbacks(repeat); repeating=false }
                        if (!repeating && !backspaceSwiping && -dx > dpf(38f) && abs(dx) > abs(dy) * 1.3f) {
                            handler.removeCallbacks(repeat)
                            backspaceSwiping = true
                            onFeedback()
                        }
                        if (backspaceSwiping) {
                            val steps = ((-dx - dpf(24f)) / dpf(20f)).toInt().coerceIn(0,128)
                            deleteRecall = dy > dpf(48f)
                            val target = if(deleteRecall)0 else steps
                            if (target != deleteSteps) {
                                deleteSteps=target
                                deleteGestureHandled=onDeleteGesture(target,false,deleteRecall) || deleteGestureHandled
                            }
                        }
                    } else if (longPressed && choices.isNotEmpty()) {
                        choiceIndex=ImeLetterTouchPolicy.selection(x,choiceBubble.x,choiceBubble.width.toFloat()/choices.size,choices.size)
                        paintChoices()
                    } else if (mode!=ImeLetterGestureMode.Glide && spec?.action is ImeKeyAction.Text && spec.action.value.length==1 && spec.action.value[0].isLetter()) {
                        val dx=x-downX;val dy=y-downY
                        val direction=ImeLetterTouchPolicy.direction(dx,dy,dpf(18f),maxOf(dpf(uxPrefs.getInt("ime_swipe_distance",26).coerceIn(16,64).toFloat()),touchSlop*1.8f))
                        if(direction==ImeLetterTouchPolicy.Direction.CURSOR) {
                            handler.removeCallbacks(hold)
                            swipeUpSecondary=false;pressed?.activeOverride=null;preview.visibility=GONE
                            if(!cursorSliding){cursorSliding=true;cursorAnchorX=downX}
                            val steps=((x-cursorAnchorX)/dpf(14f)).toInt().coerceIn(-16,16)
                            if(steps!=0){onCursorMove(steps);cursorAnchorX+=steps*dpf(14f)}
                        } else if(direction==ImeLetterTouchPolicy.Direction.SECONDARY && spec.secondary!=null && uxPrefs.getBoolean("ime_swipe_symbols",true) && event.eventTime-event.downTime>=uxPrefs.getInt("ime_swipe_delay",0)) {
                            handler.removeCallbacks(hold);cursorSliding=false;swipeUpSecondary=true
                            pressed?.activeOverride=spec.secondary;showPreview(pressed,spec.secondary,true)
                        } else if(swipeUpSecondary) { swipeUpSecondary=false;pressed?.activeOverride=null;showPreview(pressed) }
                    } else if (!longPressed && !repeating) {
                        val dx = x - downX
                        val dy = y - downY
                        if (event.eventTime - event.downTime >= uxPrefs.getInt("ime_swipe_delay", 0).coerceIn(0, 300) && uxPrefs.getBoolean("ime_swipe_symbols",true) && mode==ImeLetterGestureMode.NormalTap && !preferGlide() && spec?.secondary != null && -dy > maxOf(dpf(uxPrefs.getInt("ime_swipe_distance",26).coerceIn(16,64).toFloat()), touchSlop * 1.8f) && abs(dy) > abs(dx) * 1.15f) {
                            if (!swipeUpSecondary) {
                                handler.removeCallbacks(hold)
                                swipeUpSecondary = true
                                pressed?.activeOverride = spec.secondary
                                showPreview(pressed, spec.secondary, accented = true)
                                onFeedback()
                            }
                        } else if (swipeUpSecondary) {
                            if (-dy < dpf(14f)) {
                                swipeUpSecondary = false
                                pressed?.activeOverride = null
                                showPreview(pressed)
                            }
                        } else if (mode == ImeLetterGestureMode.Glide) {
                            val target = hit(x, y)
                            if (target != pressed) {
                                handler.removeCallbacks(hold)
                                handler.removeCallbacks(repeat)
                                pressed?.isPressed = false
                                pressed?.activeOverride = null
                                pressed = if (specOf(pressed)?.action is ImeKeyAction.Text && specOf(target)?.action is ImeKeyAction.Text) target else null
                                pressed?.isPressed = true
                                showPreview(pressed)
                            }
                        }
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    val liftedIndex = event.actionIndex
                    val liftedId = event.getPointerId(liftedIndex)
                    if (pointerActive && liftedId == activePointer) {
                        completeActivePointer(event.getX(liftedIndex), event.getY(liftedIndex))
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!pointerActive) return true
                    val index = event.findPointerIndex(activePointer)
                    if (index < 0) {
                        finishTouch()
                        return true
                    }
                    completeActivePointer(event.getX(index), event.getY(index))
                }
            }
            return true
        }

        private fun beginPointer(pointerId: Int, x: Float, y: Float) {
            activePointer = pointerId
            pointerActive = true
            downX = x
            downY = y
            pressed = hit(x, y)
            letterTrace.clear(); traceOverflow = false; trace(x,y)
            pressed?.isPressed = true
            showPreview(pressed)
            parent?.requestDisallowInterceptTouchEvent(true)
            onFeedback()
            when (specOf(pressed)?.action) {
                ImeKeyAction.Backspace -> handler.postDelayed(repeat, holdDelay())
                ImeKeyAction.Space -> handler.postDelayed(hold, holdDelay())
                is ImeKeyAction.Text -> if (specOf(pressed)?.secondary != null) {
                    handler.postDelayed(hold, holdDelay())
                }
                else -> Unit
            }
        }

        private fun holdDelay():Long=uxPrefs.getInt("ime_hold_delay",ViewConfiguration.getLongPressTimeout()).coerceIn(200,1000).toLong()
        private fun completeKey(spec: ImeKeySpec, secondary: Boolean, point: Pair<Float, Float>?, path: List<Pair<Float, Float>>) {
            if (spec.id == "numeric_emoji") { openEmojiPanel(); return }
            if (spec.id.startsWith("symbol_category_")) {
                if (listening || processing) return
                val index = spec.id.removePrefix("symbol_category_").toIntOrNull() ?: return
                symbolCategory = ImeKeyboardLayouts.symbolCategories.getOrNull(index) ?: return
                renderKeyboard(ImeKeyboardLayer.SYMBOLS, currentLanguage, currentLetterCase, lastEnterLabel, english)
                onFeedback()
                return
            }
            val action = if (secondary && spec.secondary != null) ImeKeyAction.Text(spec.secondary) else spec.action
            val text = action as? ImeKeyAction.Text
            if(symbolsVisible&&text!=null&&studioOwner!=null){sendSymbol("page",text.value);return}
            if (text == null || point == null || !onLetterTouch(text.value, point.first, point.second, path)) onAction(action)
        }

        private fun completeActivePointer(x: Float, y: Float, rollover: Boolean = false) {
            val spec = specOf(pressed)
            val wasVoice = holdingVoice
            val cancelled = voiceCancelled
            val didRepeat = repeating
            val wasLongPress = longPressed
            val selectedChoice = choices.getOrNull(choiceIndex).takeIf { wasLongPress }
            val wasSwipeSecondary = swipeUpSecondary
            val wasCursorSlide = cursorSliding
            val clearField = spec?.action == ImeKeyAction.Backspace && !repeating && !backspaceSwiping && downY-y > dpf(48f) && downY-y > abs(x-downX)*1.3f
            val wasBackspaceSwipe = backspaceSwiping
            val handledDelete = deleteGestureHandled
            val finalDeleteSteps = deleteSteps.coerceAtLeast(0)
            val recallDelete = deleteRecall
            val rejected = voiceRejected
            val terminal = hit(x, y)
            // Letter taps belong to the touch-down key, even across a neighbour boundary.
            val hadTarget = (rollover || terminal == pressed || spec?.action is ImeKeyAction.Text) && pressed != null
            trace(x,y)
            val path = if (traceOverflow || rollover) emptyList() else letterTrace.toList()
            val point = if(!preferGlide()) normalizedLetter(downX,downY) else normalizedLetter(x,y)
            finishTouch()
            when {
                clearField -> onClearField()
                wasVoice -> onVoiceEnd(cancelled)
                selectedChoice != null -> onAction(ImeKeyAction.Text(selectedChoice))
                wasCursorSlide -> Unit
                wasBackspaceSwipe -> if(handledDelete) { onDeleteGesture(finalDeleteSteps,true,recallDelete); Unit } else if(!recallDelete)repeat(finalDeleteSteps){onDeleteWord()}
                wasSwipeSecondary && spec?.secondary != null -> completeKey(spec, true, point, emptyList())
                !rejected && hadTarget && spec != null && !didRepeat -> {
                    if (!wasLongPress || spec.secondary != null) completeKey(spec, wasLongPress, point, path)
                }
            }
        }

        private fun showChoicesBubble() {
            preview.visibility=GONE
            val key=pressed?:return
            if(choiceBubble.parent==null)body.addView(choiceBubble)
            choiceBubble.removeAllViews()
            val cell=minOf(dp(42),(width/choices.size.coerceAtLeast(1))).coerceAtLeast(1)
            choices.forEach { text -> choiceBubble.addView(label(text,20f).apply { gravity=Gravity.CENTER },LinearLayout.LayoutParams(cell,dp(48))) }
            choiceBubble.layoutParams=FrameLayout.LayoutParams(cell*choices.size,dp(48))
            choiceBubble.x=(key.left+key.width/2f-cell/2f).coerceIn(0f,(width-cell*choices.size).coerceAtLeast(0).toFloat())
            choiceBubble.y=(key.top-dp(48)).toFloat()
            choiceBubble.visibility=VISIBLE;choiceBubble.bringToFront();paintChoices()
        }
        private fun paintChoices() {
            choices.forEachIndexed { index,_ -> choiceBubble.getChildAt(index)?.apply { isSelected=index==choiceIndex;setBackgroundColor(if(isSelected)palette.accent else palette.surface) } }
            pressed?.activeOverride=choices.getOrNull(choiceIndex)
        }
        private fun showPreview(key: KeyCapView?, override: String? = null, accented: Boolean = false) {
            val spec = specOf(key)
            if (!uxPrefs.getBoolean("ime_key_popup",true) || key == null || spec?.action !is ImeKeyAction.Text || holdingVoice) {
                preview.visibility = GONE
                return
            }
            val text = override ?: spec.label
            preview.tag="ime-key-popup"
            val scale = (width / 1080f).coerceAtLeast(0.1f)
            val popupWidth = (key.width + 72f * scale).toInt().coerceAtMost(width)
            val popupHeight = (146f * scale).toInt()
            preview.layoutParams = FrameLayout.LayoutParams(popupWidth, popupHeight)
            preview.show(text, accented)
            preview.x = (key.left + key.width / 2f - popupWidth / 2f).coerceIn(0f, (width - popupWidth).coerceAtLeast(0).toFloat())
            preview.y = key.top - popupHeight + 16f * scale
            preview.visibility = VISIBLE
            preview.bringToFront()
        }

        private fun hit(x: Float, y: Float): KeyCapView? {
            if (x < 0 || y < 0 || x >= width || y >= height) return null
            val rowIndex = (y * rows.size / height.coerceAtLeast(1)).toInt().coerceIn(0, rows.lastIndex.coerceAtLeast(0))
            val row = rows.getOrNull(rowIndex) ?: return null
            val offset = rows.take(rowIndex).sumOf { it.size }
            if(keyboardForm==ImeKeyboardForm.Split&&row.size>1){val middle=row.size/2;val a=getChildAt(offset+middle-1);val b=getChildAt(offset+middle);if(x>=a.right&&x<b.left)return null}
            return row.indices.mapNotNull { getChildAt(offset + it) as? KeyCapView }
                .minByOrNull { abs(x - (it.left + it.right) / 2f) }
        }

        private fun finishTouch() {
            choices=emptyList();choiceIndex=0;choiceBubble.visibility=GONE
            letterTrace.clear(); traceOverflow = false
            handler.removeCallbacks(hold)
            handler.removeCallbacks(repeat)
            pressed?.isPressed = false
            pressed?.activeOverride = null
            pressed?.cursorSlideActive = false
            preview.visibility = GONE
            pressed = null
            pointerActive = false
            activePointer = -1
            longPressed = false
            swipeUpSecondary = false
            cursorSliding = false
            backspaceSwiping = false
            deleteGestureHandled=false; deleteSteps=-1; deleteRecall=false
            repeating = false
            holdingVoice = false
            voiceCancelled = false
            voiceRejected = false
            post{paintPageSymbols()}
        }

        fun pointerIsActive():Boolean=pointerActive
        fun cancelTouch() {
            keyboardSwipe.cancel()
            val wasVoice = holdingVoice
            if(backspaceSwiping)onDeleteGesture(0,true,true)
            finishTouch()
            if (wasVoice) onVoiceEnd(true)
        }

        override fun onDetachedFromWindow() {
            cancelTouch()
            super.onDetachedFromWindow()
        }
    }

    private inner class LevelView(context: Context) : View(context) {
        private val samples = FloatArray(25)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accent; strokeCap = Paint.Cap.ROUND }
        fun push(value: Float) {
            samples.copyInto(samples, 0, 1)
            samples[samples.lastIndex] = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
            invalidate()
        }
        fun clear() { samples.fill(0f); invalidate() }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            paint.strokeWidth = dp(3).toFloat()
            val spacing = width.toFloat() / samples.size
            samples.forEachIndexed { index, value ->
                val amplitude = if (value < 0.02f) 0f else value
                val halfHeight = (height * 0.42f * amplitude).coerceAtLeast(dp(1).toFloat())
                val x = spacing * (index + 0.5f)
                canvas.drawLine(x, height / 2f - halfHeight, x, height / 2f + halfHeight, paint)
            }
        }
    }
}
