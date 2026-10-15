package com.shirulot.myshader

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.annotation.DrawableRes
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 独立的 Shader 练习页：只负责把 OpenGL Surface 和少量状态文字放到屏幕上。
 * 具体的 Shader 编译、纹理上传和绘制由 ShaderRenderer 处理，便于后续只改 .frag 文件。
 */
class ShaderDemoActivity : ComponentActivity() {
    private lateinit var shaderSurfaceView: ShaderSurfaceView
    private lateinit var statusText: TextView
    private lateinit var controlPanel: LinearLayout
    private lateinit var expandControlsButton: TextView
    // 用请求编号丢弃旧图片的检测结果，任务随页面销毁取消。
    private var imageRequestId = 0
    private var faceDetectionJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        statusText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            text = getString(R.string.shader_demo_status_loading)
            textSize = 13f
            setTextIsSelectable(true)
        }

        val fragmentShaderAsset = intent.getStringExtra(EXTRA_FRAGMENT_SHADER_ASSET)
            ?: DEFAULT_FRAGMENT_SHADER_ASSET
        val demoTitle = intent.getStringExtra(EXTRA_DEMO_TITLE)
            ?: getString(R.string.demo_passthrough_title)
        val initialWhitenStrength = intent.getFloatExtra(
            EXTRA_INITIAL_WHITEN_STRENGTH,
            DEFAULT_WHITEN_STRENGTH,
        )
        val initialBrightenStrength = intent.getFloatExtra(
            EXTRA_INITIAL_BRIGHTEN_STRENGTH,
            DEFAULT_BRIGHTEN_STRENGTH,
        )
        val initialBlackCircleStrength = intent.getFloatExtra(
            EXTRA_INITIAL_BLACK_CIRCLE_STRENGTH,
            DEFAULT_BLACK_CIRCLE_STRENGTH,
        )
        val initialBigEyeStrength = intent.getFloatExtra(
            EXTRA_INITIAL_BIG_EYE_STRENGTH,
            DEFAULT_BIG_EYE_STRENGTH,
        )

        val initialSlimFaceStrength = intent.getFloatExtra(
            EXTRA_INITIAL_SLIM_FACE_STRENGTH,
            DEFAULT_SLIM_FACE_STRENGTH,
        )
        val initialLipstickStrength = intent.getFloatExtra(
            EXTRA_INITIAL_LIPSTICK_STRENGTH,
            DEFAULT_LIPSTICK_STRENGTH,
        )
        // 腮红使用独立参数，避免与口红强度共用状态。
        val initialBlushStrength = intent.getFloatExtra(
            EXTRA_INITIAL_BLUSH_STRENGTH,
            DEFAULT_BLUSH_STRENGTH,
        ).coerceIn(BLUSH_STRENGTH_MIN, BLUSH_STRENGTH_MAX)
        // 范围保存满权重区域的大小，与腮红颜色强度分别调节。
        val initialBlushRange = intent.getFloatExtra(
            EXTRA_INITIAL_BLUSH_RANGE,
            DEFAULT_BLUSH_RANGE,
        ).coerceIn(BLUSH_RANGE_MIN, BLUSH_RANGE_MAX)
        // 眼影独立控制混色强度，默认 1.00 保持当前练习的输出。
        val initialEyeshadowStrength = intent.getFloatExtra(
            EXTRA_INITIAL_EYESHADOW_STRENGTH,
            DEFAULT_EYESHADOW_STRENGTH,
        ).coerceIn(EYESHADOW_STRENGTH_MIN, EYESHADOW_STRENGTH_MAX)
        val showWhitenStrengthControl = intent.getBooleanExtra(
            EXTRA_SHOW_WHITEN_STRENGTH_CONTROL,
            false,
        )
        val showBrightenStrengthControl = intent.getBooleanExtra(
            EXTRA_SHOW_BRIGHTEN_STRENGTH_CONTROL,
            false,
        )
        val showBlackCircleStrengthControl = intent.getBooleanExtra(
            EXTRA_SHOW_BLACK_CIRCLE_STRENGTH_CONTROL,
            false,
        )
        val showBigEyeStrengthControl = intent.getBooleanExtra(
            EXTRA_SHOW_BIG_EYE_STRENGTH_CONTROL,
            false,
        )

        val showSlimFaceStrengthControl = intent.getBooleanExtra(
            EXTRA_SHOW_SLIM_FACE_STRENGTH_CONTROL,
            false,
        )
        val showLipstickStrengthControl = intent.getBooleanExtra(
            EXTRA_SHOW_LIPSTICK_STRENGTH_CONTROL,
            false,
        )
        val showBlushStrengthControl = intent.getBooleanExtra(
            EXTRA_SHOW_BLUSH_STRENGTH_CONTROL,
            false,
        )
        val showBlushRangeControl = intent.getBooleanExtra(
            EXTRA_SHOW_BLUSH_RANGE_CONTROL,
            false,
        )
        // 仅由使用眼影强度的 Demo 开启此控件。
        val showEyeshadowStrengthControl = intent.getBooleanExtra(
            EXTRA_SHOW_EYESHADOW_STRENGTH_CONTROL,
            false,
        )
        val showBlurStrengthControl = intent.getBooleanExtra(
            EXTRA_SHOW_BLUR_STRENGTH_CONTROL,
            false,
        )
        val showWarmthStrengthControl = intent.getBooleanExtra(
            EXTRA_SHOW_WARMTH_STRENGTH_CONTROL,
            false,
        )
        val showSaturationStrengthControl = intent.getBooleanExtra(
            EXTRA_SHOW_SATURATION_STRENGTH_CONTROL,
            false,
        )

        shaderSurfaceView = ShaderSurfaceView(this, fragmentShaderAsset) { message ->
            // GLSurfaceView 的回调运行在 GL 线程，状态文字必须切回主线程更新。
            runOnUiThread {
                if (!isFinishing) {
                    statusText.text = message
                }
            }
        }
        // 按入口配置初始化各效果参数，与滑条首次显示的数值一致。
        shaderSurfaceView.setWhitenStrength(initialWhitenStrength)
        shaderSurfaceView.setBrightenStrength(initialBrightenStrength)
        shaderSurfaceView.setBlackCircleStrength(initialBlackCircleStrength)
        shaderSurfaceView.setBigEyeStrength(initialBigEyeStrength)
        shaderSurfaceView.setSlimFaceStrength(initialSlimFaceStrength)
        shaderSurfaceView.setLipstickStrength(initialLipstickStrength)
        // 独立初始化腮红；默认 0.00 时保持原图。
        shaderSurfaceView.setBlushStrength(initialBlushStrength)
        // 默认满权重区域延伸到归一化距离 0.40。
        shaderSurfaceView.setBlushRange(initialBlushRange)
        // 眼影强度独立上传，0.00 为原图，1.00 为完整的当前效果。
        shaderSurfaceView.setEyeshadowStrength(initialEyeshadowStrength)
        shaderSurfaceView.setBlurStrength(DEFAULT_BLUR_STRENGTH)
        shaderSurfaceView.setSaturationStrength(DEFAULT_SATURATION_STRENGTH)

        val root = FrameLayout(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_background))
        }
        root.addView(
            shaderSurfaceView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val panelHorizontalPadding = dp(16)
        val panelVerticalPadding = dp(12)
        controlPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                panelHorizontalPadding,
                panelVerticalPadding,
                panelHorizontalPadding,
                panelVerticalPadding,
            )
            setBackgroundColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_panel))
            addView(LinearLayout(this@ShaderDemoActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@ShaderDemoActivity).apply {
                    setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
                    text = getString(R.string.shader_demo_title_format, demoTitle)
                    textSize = 17f
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(TextView(this@ShaderDemoActivity).apply {
                    setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
                    setText(R.string.shader_demo_controls_collapse)
                    textSize = 13f
                    contentDescription = getString(R.string.shader_demo_controls_collapse_content_description)
                    setPadding(dp(12), dp(8), 0, dp(8))
                    setOnClickListener { collapseControls() }
                })
            })
            addView(statusText)
            addSourceImageControl(this)
            // 第三方许可随 App 提供，可在离线状态阅读。
            addView(TextView(this@ShaderDemoActivity).apply {
                setText(R.string.open_source_licenses)
                setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener { OpenSourceLicenses.show(this@ShaderDemoActivity) }
            })
            if (showWhitenStrengthControl) {
                addWhitenStrengthControl(this, initialWhitenStrength)
            }
            if (showBrightenStrengthControl) {
                addBrightenStrengthControl(this, initialBrightenStrength)
            }
            if (showBlackCircleStrengthControl) {
                addBlackCircleStrengthControl(this, initialBlackCircleStrength)
            }
            if (showBigEyeStrengthControl) {
                addBigEyeStrengthControl(this, initialBigEyeStrength)
            }

            if (showSlimFaceStrengthControl) {
                addSlimFaceStrengthControl(this, initialSlimFaceStrength)
            }
            if (showLipstickStrengthControl) {
                addLipstickStrengthControl(this, initialLipstickStrength)
            }
            // 按当前 Demo 配置展示腮红控件，其他 Demo 默认隐藏。
            if (showBlushStrengthControl) {
                addBlushStrengthControl(this, initialBlushStrength)
            }
            // 范围控件调节满权重区域大小，独立于颜色强度。
            if (showBlushRangeControl) {
                addBlushRangeControl(this, initialBlushRange)
            }
            // 眼影单独调节混色强度。
            if (showEyeshadowStrengthControl) {
                addEyeshadowStrengthControl(this, initialEyeshadowStrength)
            }
            if (showBlurStrengthControl) {
                addBlurStrengthControl(this)
            }
            if (showWarmthStrengthControl) {
                addWarmthStrengthControl(this)
            }
            if (showSaturationStrengthControl) {
                addSaturationStrengthControl(this)
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(controlPanel) { view, windowInsets ->
            val navigationBarInsets = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars())
            // 保留面板原有间距，并把交互内容抬到三键导航或手势条的安全区域内。
            view.setPadding(
                panelHorizontalPadding,
                panelVerticalPadding,
                panelHorizontalPadding,
                panelVerticalPadding + navigationBarInsets.bottom,
            )
            windowInsets
        }
        root.addView(
            controlPanel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ),
        )
        // 面板收起后，只在底部保留展开入口，完整控制内容不再覆盖测试图片。
        expandControlsButton = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            setBackgroundColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_panel))
            setText(R.string.shader_demo_controls_expand)
            textSize = 13f
            gravity = Gravity.CENTER
            contentDescription = getString(R.string.shader_demo_controls_expand_content_description)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = android.view.View.GONE
            setOnClickListener { expandControls() }
        }
        root.addView(
            expandControlsButton,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply {
                bottomMargin = dp(12)
            },
        )
        ViewCompat.setOnApplyWindowInsetsListener(expandControlsButton) { view, windowInsets ->
            val navigationBarInsets = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars())
            (view.layoutParams as FrameLayout.LayoutParams).apply {
                bottomMargin = dp(12) + navigationBarInsets.bottom
                view.layoutParams = this
            }
            windowInsets
        }

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        shaderSurfaceView.onResume()
    }

    override fun onPause() {
        shaderSurfaceView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        // 让 GPU 资源在 GL 线程释放，避免 Activity 退出时留下纹理和 Program。
        shaderSurfaceView.release()
        super.onDestroy()
    }

    /** 让完整面板下滑出屏，收起后不再覆盖测试图片。 */
    private fun collapseControls() {
        controlPanel.animate().cancel()
        expandControlsButton.animate().cancel()
        controlPanel.animate()
            .translationY(controlPanel.height.toFloat())
            .setDuration(CONTROL_PANEL_ANIMATION_DURATION_MS)
            .withEndAction {
                // INVISIBLE 保留已测量高度，展开时可以从底部稳定地上滑回来。
                controlPanel.visibility = android.view.View.INVISIBLE
                controlPanel.translationY = 0f
                expandControlsButton.apply {
                    alpha = 0f
                    translationY = dp(EXPAND_BUTTON_ENTER_OFFSET_DP).toFloat()
                    visibility = android.view.View.VISIBLE
                    animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(CONTROL_PANEL_ANIMATION_DURATION_MS)
                        .start()
                }
            }
            .start()
    }

    /** 隐藏底部入口，并让完整面板从屏幕底部上滑回来。 */
    private fun expandControls() {
        controlPanel.animate().cancel()
        expandControlsButton.animate().cancel()
        expandControlsButton.animate()
            .alpha(0f)
            .translationY(dp(EXPAND_BUTTON_ENTER_OFFSET_DP).toFloat())
            .setDuration(CONTROL_PANEL_ANIMATION_DURATION_MS)
            .withEndAction {
                expandControlsButton.visibility = android.view.View.GONE
                controlPanel.apply {
                    translationY = height.toFloat()
                    visibility = android.view.View.VISIBLE
                    animate()
                        .translationY(0f)
                        .setDuration(CONTROL_PANEL_ANIMATION_DURATION_MS)
                        .start()
                }
            }
            .start()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    /** 每次选图重新检测，只有最新请求可以提交整套人脸数据。 */
    private fun selectSourceImage(@DrawableRes imageRes: Int) {
        val requestId = ++imageRequestId
        faceDetectionJob?.cancel()
        shaderSurfaceView.setSourceImage(imageRes)
        faceDetectionJob = lifecycleScope.launch {
            try {
                // 原生检测可能无法即时取消；返回后仍需检查请求编号。
                val faces = withContext(IO) {
                    MediaPipeFaceDetector.detect(applicationContext, imageRes)
                }
                if (requestId != imageRequestId) return@launch
                val imageName = resources.getResourceEntryName(imageRes)
                val landmarks = FaceAnalysis.singleFaceOrNull(faces)
                Log.i("FaceAnalysis", "detector=MediaPipe, image=$imageName, faceCount=${faces.size}, pointCounts=${faces.map { it.size / 2 }}")
                if (landmarks == null) {
                    Log.w("FaceAnalysis", "image=$imageName，非有效单脸数据，保持人脸效果关闭")
                    return@launch
                }
                val face = FaceAnalysis.calculateFaceRegion(landmarks)
                val eyes = FaceAnalysis.calculateEyeRegions(landmarks)
                // 眼影轮廓使用本次检测的原始 UV；退化时仅关闭眼影通道。
                val eyeshadowContours = FaceAnalysis.calculateEyeshadowContours(landmarks)
                // 将真实脸颊点转换为左右腮红中心和半径，和其他区域一起提交给 GL 线程。
                val blush = FaceAnalysis.calculateBlushRegions(landmarks)
                val lip = FaceAnalysis.calculateLipRegion(landmarks)
                val innerLip = FaceAnalysis.calculateInnerLipRegion(landmarks)
                // 保留完整边界点，供 Shader 表现唇峰和内嘴形状。
                val lipContours = FaceAnalysis.calculateLipContours(landmarks)
                val slimPairs = FaceAnalysis.calculateSlimFacePairs(landmarks)
                shaderSurfaceView.setFaceAnalysis(face, eyes, lip, innerLip, slimPairs, lipContours, blush, eyeshadowContours)
                Log.i("FaceAnalysis", "image=$imageName, pointCount=${landmarks.size / 2}, center=$face")
                Log.i("FaceAnalysis", "leftEye=${eyes.first}, rightEye=${eyes.second}, lipRegion=$lip, innerLipRegion=$innerLip")
                Log.i("FaceAnalysis", "leftBlush=${blush.first}, rightBlush=${blush.second}")
                slimPairs.forEachIndexed { index, pair ->
                    Log.i("FaceAnalysis", "slimPair[$index]=${pair.origin} -> ${pair.target}")
                }
            } catch (cancelled: CancellationException) {
                // 切图或关闭页面产生的取消不应清除新请求的人脸状态。
                throw cancelled
            } catch (error: Exception) {
                if (requestId == imageRequestId) {
                    shaderSurfaceView.clearFaceAnalysis()
                    Log.e("FaceAnalysis", "当前图片人脸分析失败", error)
                }
            }
        }
    }

    private fun addSourceImageControl(panel: LinearLayout) {
        val sourceImageText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            text = getString(R.string.shader_demo_source_image_label)
            textSize = 13f
        }
        val originalImageButton = sourceImageRadioButton(R.string.shader_demo_source_image_original)
        val detailImageButton = sourceImageRadioButton(R.string.shader_demo_source_image_detail)
        val twoFacesButton = sourceImageRadioButton(R.string.shader_demo_source_image_two_faces)
        // 张嘴样本用于检查口红遮罩是否避开牙齿和口腔。
        val openMouthButton = sourceImageRadioButton(R.string.shader_demo_source_image_open_mouth)
        val sourceImageGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            addView(originalImageButton)
            addView(detailImageButton)
            addView(twoFacesButton)
            addView(openMouthButton)
            setOnCheckedChangeListener { _, checkedId ->
                val selectedImageRes = when (checkedId) {
                    originalImageButton.id -> R.drawable.lesson_face
                    detailImageButton.id -> R.drawable.lesson_face_detail
                    twoFacesButton.id -> R.drawable.lesson_two_faces
                    openMouthButton.id -> R.drawable.lesson_open_mouth
                    else -> return@setOnCheckedChangeListener
                }
                // 所有图片统一走纹理切换和重新检测入口。
                selectSourceImage(selectedImageRes)
            }
        }
        // 原练习图保持默认选中，新图片可在任意 Demo 中随时切换。
        originalImageButton.isChecked = true
        panel.addView(
            sourceImageText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        // 图片选项增多时允许横向滚动，避免窄屏裁掉最后一个选项。
        val sourceImageScroll = android.widget.HorizontalScrollView(this).apply {
            addView(sourceImageGroup)
        }
        panel.addView(
            sourceImageScroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun sourceImageRadioButton(textRes: Int): RadioButton =
        RadioButton(this).apply {
            id = android.view.View.generateViewId()
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            setText(textRes)
            textSize = 13f
        }

    private fun addWhitenStrengthControl(panel: LinearLayout, initialValue: Float) {
        val strengthText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            textSize = 13f
            text = getString(R.string.shader_demo_whiten_strength_label, initialValue)
        }
        val strengthSeekBar = SeekBar(this).apply {
            max = WHITEN_STRENGTH_PROGRESS_MAX
            progress = whitenStrengthToProgress(initialValue)
            contentDescription = getString(R.string.shader_demo_whiten_strength_content_description)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = whitenStrengthFromProgress(progress)
                    strengthText.text = getString(R.string.shader_demo_whiten_strength_label, value)
                    shaderSurfaceView.setWhitenStrength(value)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        panel.addView(
            strengthText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        panel.addView(
            strengthSeekBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    /** 将提亮强度映射为 0.00 到 1.00，并上传给 Shader uniform。 */
    private fun addBrightenStrengthControl(panel: LinearLayout, initialValue: Float) {
        val strengthText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            textSize = 13f
            text = getString(R.string.shader_demo_brighten_strength_label, initialValue)
        }
        val strengthSeekBar = SeekBar(this).apply {
            max = BRIGHTEN_STRENGTH_PROGRESS_MAX
            progress = brightenStrengthToProgress(initialValue)
            contentDescription = getString(R.string.shader_demo_brighten_strength_content_description)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = brightenStrengthFromProgress(progress)
                    strengthText.text = getString(R.string.shader_demo_brighten_strength_label, value)
                    // 将提亮强度上传给当前 Shader。
                    shaderSurfaceView.setBrightenStrength(value)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        panel.addView(
            strengthText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        panel.addView(
            strengthSeekBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    /** 将黑眼圈提亮系数映射为 0.00 到 0.15，并上传给 Shader uniform。 */
    private fun addBlackCircleStrengthControl(panel: LinearLayout, initialValue: Float) {
        val strengthText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            textSize = 13f
            text = getString(R.string.shader_demo_black_circle_strength_label, initialValue)
        }
        val strengthSeekBar = SeekBar(this).apply {
            max = BLACK_CIRCLE_STRENGTH_PROGRESS_MAX
            progress = blackCircleStrengthToProgress(initialValue)
            contentDescription = getString(R.string.shader_demo_black_circle_strength_content_description)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = blackCircleStrengthFromProgress(progress)
                    strengthText.text = getString(R.string.shader_demo_black_circle_strength_label, value)
                    // 将黑眼圈提亮系数上传给当前 Shader。
                    shaderSurfaceView.setBlackCircleStrength(value)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        panel.addView(
            strengthText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        panel.addView(
            strengthSeekBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    /** 将大眼强度按 0.005 步长映射为 0.00 到 0.15，并上传给 Shader uniform。 */
    private fun addBigEyeStrengthControl(panel: LinearLayout, initialValue: Float) {
        val strengthText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            textSize = 13f
            text = getString(R.string.shader_demo_big_eye_strength_label, initialValue)
        }
        val strengthSeekBar = SeekBar(this).apply {
            max = BIG_EYE_STRENGTH_PROGRESS_MAX
            progress = bigEyeStrengthToProgress(initialValue)
            contentDescription = getString(R.string.shader_demo_big_eye_strength_content_description)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = bigEyeStrengthFromProgress(progress)
                    strengthText.text = getString(R.string.shader_demo_big_eye_strength_label, value)
                    // 将大眼强度上传给当前 Shader。
                    shaderSurfaceView.setBigEyeStrength(value)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        panel.addView(
            strengthText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        panel.addView(
            strengthSeekBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }


    /** 将瘦脸强度按 0.005 步长映射为 0.00 到 0.05，并上传给 Shader uniform。 */
    private fun addSlimFaceStrengthControl(panel: LinearLayout, initialValue: Float) {
        val strengthText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            textSize = 13f
            text = getString(R.string.shader_demo_slim_face_strength_label, initialValue)
        }
        val strengthSeekBar = SeekBar(this).apply {
            max = SLIM_FACE_STRENGTH_PROGRESS_MAX
            progress = slimFaceStrengthToProgress(initialValue)
            contentDescription = getString(R.string.shader_demo_slim_face_strength_content_description)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = slimFaceStrengthFromProgress(progress)
                    strengthText.text = getString(R.string.shader_demo_slim_face_strength_label, value)
                    // 将瘦脸强度上传给当前 Shader。
                    shaderSurfaceView.setSlimFaceStrength(value)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        panel.addView(
            strengthText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        panel.addView(
            strengthSeekBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    /** 将口红强度按 0.01 步长映射为 0.00 到 0.50，并上传给 Shader uniform。 */
    private fun addLipstickStrengthControl(panel: LinearLayout, initialValue: Float) {
        val strengthText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            textSize = 13f
            text = getString(R.string.shader_demo_lipstick_strength_label, initialValue)
        }
        val strengthSeekBar = SeekBar(this).apply {
            max = LIPSTICK_STRENGTH_PROGRESS_MAX
            progress = lipstickStrengthToProgress(initialValue)
            contentDescription = getString(R.string.shader_demo_lipstick_strength_content_description)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = lipstickStrengthFromProgress(progress)
                    strengthText.text = getString(R.string.shader_demo_lipstick_strength_label, value)
                    // 将口红强度上传给当前 Shader。
                    shaderSurfaceView.setLipstickStrength(value)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        panel.addView(
            strengthText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        panel.addView(
            strengthSeekBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    /** 独立腮红滑条只更新 blushStrength，文字和无障碍说明使用资源。 */
    private fun addBlushStrengthControl(panel: LinearLayout, initialValue: Float) {
        val strengthText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            textSize = 13f
            text = getString(R.string.shader_demo_blush_strength_label, initialValue)
        }
        val strengthSeekBar = SeekBar(this).apply {
            max = BLUSH_STRENGTH_PROGRESS_MAX
            progress = blushStrengthToProgress(initialValue)
            contentDescription = getString(R.string.shader_demo_blush_strength_content_description)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = blushStrengthFromProgress(progress)
                    strengthText.text = getString(R.string.shader_demo_blush_strength_label, value)
                    // 经 GL 队列更新独立腮红强度，避免在 UI 线程操作渲染状态。
                    shaderSurfaceView.setBlushStrength(value)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        panel.addView(
            strengthText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        panel.addView(
            strengthSeekBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    /** 腮红范围控制满权重区域大小；数值越大，明显着色区域越大。 */
    private fun addBlushRangeControl(panel: LinearLayout, initialValue: Float) {
        val rangeText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            textSize = 13f
            text = getString(R.string.shader_demo_blush_range_label, initialValue)
        }
        val rangeSeekBar = SeekBar(this).apply {
            max = BLUSH_RANGE_PROGRESS_MAX
            progress = blushRangeToProgress(initialValue)
            contentDescription = getString(R.string.shader_demo_blush_range_content_description)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = blushRangeFromProgress(progress)
                    rangeText.text = getString(R.string.shader_demo_blush_range_label, value)
                    // 通过 GL 队列直接传递范围值，Shader 按同一方向扩大着色区域。
                    shaderSurfaceView.setBlushRange(value)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        panel.addView(
            rangeText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        panel.addView(
            rangeSeekBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    /** 眼影滑条以 0.01 步长更新独立强度，保留现有遮罩与羽化计算。 */
    private fun addEyeshadowStrengthControl(panel: LinearLayout, initialValue: Float) {
        val strengthText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            textSize = 13f
            text = getString(R.string.shader_demo_eyeshadow_strength_label, initialValue)
        }
        val strengthSeekBar = SeekBar(this).apply {
            max = EYESHADOW_STRENGTH_PROGRESS_MAX
            progress = eyeshadowStrengthToProgress(initialValue)
            contentDescription = getString(R.string.shader_demo_eyeshadow_strength_content_description)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = eyeshadowStrengthFromProgress(progress)
                    strengthText.text = getString(R.string.shader_demo_eyeshadow_strength_label, value)
                    // 通过 GL 队列将滑条值传给 eyeshadowStrength。
                    shaderSurfaceView.setEyeshadowStrength(value)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        panel.addView(
            strengthText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        panel.addView(
            strengthSeekBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun addBlurStrengthControl(panel: LinearLayout) {
        val strengthText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            textSize = 13f
            text = getString(R.string.shader_demo_blur_strength_label, DEFAULT_BLUR_STRENGTH)
        }
        val strengthSeekBar = SeekBar(this).apply {
            max = BLUR_STRENGTH_PROGRESS_MAX
            progress = BLUR_STRENGTH_DEFAULT_PROGRESS
            contentDescription = getString(R.string.shader_demo_blur_strength_content_description)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = blurStrengthFromProgress(progress)
                    strengthText.text = getString(R.string.shader_demo_blur_strength_label, value)
                    shaderSurfaceView.setBlurStrength(value)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        panel.addView(
            strengthText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        panel.addView(
            strengthSeekBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    /** 暖色补正映射为 0.00 到 1.00，并上传给 Shader uniform。 */
    private fun addWarmthStrengthControl(panel: LinearLayout) {
        val strengthText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            textSize = 13f
            text = getString(R.string.shader_demo_warmth_strength_label, DEFAULT_WARMTH_STRENGTH)
        }
        val strengthSeekBar = SeekBar(this).apply {
            max = WARMTH_STRENGTH_PROGRESS_MAX
            progress = WARMTH_STRENGTH_DEFAULT_PROGRESS
            contentDescription = getString(R.string.shader_demo_warmth_strength_content_description)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = warmthStrengthFromProgress(progress)
                    strengthText.text = getString(R.string.shader_demo_warmth_strength_label, value)
                    // 将暖色补正强度上传给当前 Shader。
                    shaderSurfaceView.setWarmthStrength(value)

                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        panel.addView(
            strengthText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        panel.addView(
            strengthSeekBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    /** 饱和度映射为 0.00 到 0.30，并上传给 Shader uniform。 */
    private fun addSaturationStrengthControl(panel: LinearLayout) {
        val strengthText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@ShaderDemoActivity, R.color.shader_demo_text))
            textSize = 13f
            text = getString(R.string.shader_demo_saturation_strength_label, DEFAULT_SATURATION_STRENGTH)
        }
        val strengthSeekBar = SeekBar(this).apply {
            max = SATURATION_STRENGTH_PROGRESS_MAX
            progress = SATURATION_STRENGTH_DEFAULT_PROGRESS
            contentDescription = getString(R.string.shader_demo_saturation_strength_content_description)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = saturationStrengthFromProgress(progress)
                    strengthText.text = getString(R.string.shader_demo_saturation_strength_label, value)
                    // 将饱和度强度上传给当前 Shader。
                    shaderSurfaceView.setSaturationStrength(value)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        panel.addView(
            strengthText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        panel.addView(
            strengthSeekBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun blurStrengthFromProgress(progress: Int): Float =
        (BLUR_STRENGTH_MIN + progress * BLUR_STRENGTH_STEP).coerceAtMost(BLUR_STRENGTH_MAX)

    private fun warmthStrengthFromProgress(progress: Int): Float =
        (WARMTH_STRENGTH_MIN + progress * WARMTH_STRENGTH_STEP).coerceAtMost(WARMTH_STRENGTH_MAX)

    private fun saturationStrengthFromProgress(progress: Int): Float =
        (SATURATION_STRENGTH_MIN + progress * SATURATION_STRENGTH_STEP)
            .coerceAtMost(SATURATION_STRENGTH_MAX)

    /** 将初始美白值映射为 SeekBar 进度，保证页面首次显示与 Shader 初值一致。 */
    private fun whitenStrengthToProgress(value: Float): Int =
        ((value.coerceIn(WHITEN_STRENGTH_MIN, WHITEN_STRENGTH_MAX) - WHITEN_STRENGTH_MIN) /
                WHITEN_STRENGTH_STEP).toInt()

    private fun whitenStrengthFromProgress(progress: Int): Float =
        (WHITEN_STRENGTH_MIN + progress * WHITEN_STRENGTH_STEP)
            .coerceAtMost(WHITEN_STRENGTH_MAX)

    private fun brightenStrengthToProgress(value: Float): Int =
        ((value.coerceIn(BRIGHTEN_STRENGTH_MIN, BRIGHTEN_STRENGTH_MAX) - BRIGHTEN_STRENGTH_MIN) /
                BRIGHTEN_STRENGTH_STEP).toInt()

    private fun brightenStrengthFromProgress(progress: Int): Float =
        (BRIGHTEN_STRENGTH_MIN + progress * BRIGHTEN_STRENGTH_STEP)
            .coerceAtMost(BRIGHTEN_STRENGTH_MAX)

    private fun blackCircleStrengthToProgress(value: Float): Int =
        ((value.coerceIn(BLACK_CIRCLE_STRENGTH_MIN, BLACK_CIRCLE_STRENGTH_MAX) - BLACK_CIRCLE_STRENGTH_MIN) /
                BLACK_CIRCLE_STRENGTH_STEP).toInt()

    private fun blackCircleStrengthFromProgress(progress: Int): Float =
        (BLACK_CIRCLE_STRENGTH_MIN + progress * BLACK_CIRCLE_STRENGTH_STEP)
            .coerceAtMost(BLACK_CIRCLE_STRENGTH_MAX)

    private fun bigEyeStrengthToProgress(value: Float): Int =
        ((value.coerceIn(BIG_EYE_STRENGTH_MIN, BIG_EYE_STRENGTH_MAX) - BIG_EYE_STRENGTH_MIN) /
                BIG_EYE_STRENGTH_STEP).toInt()

    private fun bigEyeStrengthFromProgress(progress: Int): Float =
        (BIG_EYE_STRENGTH_MIN + progress * BIG_EYE_STRENGTH_STEP)
            .coerceAtMost(BIG_EYE_STRENGTH_MAX)

    private fun slimFaceStrengthToProgress(value: Float): Int =
        ((value.coerceIn(SLIM_FACE_STRENGTH_MIN, SLIM_FACE_STRENGTH_MAX) - SLIM_FACE_STRENGTH_MIN) /
                SLIM_FACE_STRENGTH_STEP).toInt()

    private fun slimFaceStrengthFromProgress(progress: Int): Float =
        (SLIM_FACE_STRENGTH_MIN + progress * SLIM_FACE_STRENGTH_STEP)
            .coerceAtMost(SLIM_FACE_STRENGTH_MAX)

    /** 腮红滑条以 0.01 为步长，数值转换与口红独立维护。 */
    private fun blushStrengthToProgress(value: Float): Int =
        ((value.coerceIn(BLUSH_STRENGTH_MIN, BLUSH_STRENGTH_MAX) - BLUSH_STRENGTH_MIN) /
                BLUSH_STRENGTH_STEP).toInt()

    private fun blushStrengthFromProgress(progress: Int): Float =
        (BLUSH_STRENGTH_MIN + progress * BLUSH_STRENGTH_STEP)
            .coerceAtMost(BLUSH_STRENGTH_MAX)

    /** 将腮红着色范围按 0.01 步长映射到独立滑条，四舍五入避免浮点误差少一格。 */
    private fun blushRangeToProgress(value: Float): Int =
        ((value.coerceIn(BLUSH_RANGE_MIN, BLUSH_RANGE_MAX) - BLUSH_RANGE_MIN) /
                BLUSH_RANGE_STEP).roundToInt().coerceIn(0, BLUSH_RANGE_PROGRESS_MAX)

    private fun blushRangeFromProgress(progress: Int): Float =
        (BLUSH_RANGE_MIN + progress * BLUSH_RANGE_STEP)
            .coerceAtMost(BLUSH_RANGE_MAX)

    /** 四舍五入到滑条刻度，避免 0.01 步长的浮点误差导致少一格。 */
    private fun eyeshadowStrengthToProgress(value: Float): Int =
        ((value.coerceIn(EYESHADOW_STRENGTH_MIN, EYESHADOW_STRENGTH_MAX) - EYESHADOW_STRENGTH_MIN) /
                EYESHADOW_STRENGTH_STEP).roundToInt().coerceIn(0, EYESHADOW_STRENGTH_PROGRESS_MAX)

    /** 向右拖动时强度递增，并限制在 0.00 到 1.00。 */
    private fun eyeshadowStrengthFromProgress(progress: Int): Float =
        (EYESHADOW_STRENGTH_MIN + progress * EYESHADOW_STRENGTH_STEP)
            .coerceIn(EYESHADOW_STRENGTH_MIN, EYESHADOW_STRENGTH_MAX)

    private fun lipstickStrengthToProgress(value: Float): Int =
        ((value.coerceIn(LIPSTICK_STRENGTH_MIN, LIPSTICK_STRENGTH_MAX) - LIPSTICK_STRENGTH_MIN) /
                LIPSTICK_STRENGTH_STEP).toInt()

    private fun lipstickStrengthFromProgress(progress: Int): Float =
        (LIPSTICK_STRENGTH_MIN + progress * LIPSTICK_STRENGTH_STEP)
            .coerceAtMost(LIPSTICK_STRENGTH_MAX)

    companion object {
        private const val EXTRA_FRAGMENT_SHADER_ASSET = "fragment_shader_asset"
        private const val EXTRA_DEMO_TITLE = "demo_title"
        private const val EXTRA_INITIAL_WHITEN_STRENGTH = "initial_whiten_strength"
        private const val EXTRA_INITIAL_BRIGHTEN_STRENGTH = "initial_brighten_strength"
        private const val EXTRA_INITIAL_BLACK_CIRCLE_STRENGTH = "initial_black_circle_strength"
        private const val EXTRA_INITIAL_BIG_EYE_STRENGTH = "initial_big_eye_strength"
        private const val EXTRA_INITIAL_SLIM_FACE_STRENGTH = "initial_slim_face_strength"
        private const val EXTRA_INITIAL_LIPSTICK_STRENGTH = "initial_lipstick_strength"
        // 腮红使用独立 Intent 字段，入口与控件保持同一含义。
        private const val EXTRA_INITIAL_BLUSH_STRENGTH = "initial_blush_strength"
        // 着色范围与混色强度使用不同字段，避免含义混淆。
        private const val EXTRA_INITIAL_BLUSH_RANGE = "initial_blush_range"
        // 眼影初值与展示开关独立传递，便于按 Demo 配置。
        private const val EXTRA_INITIAL_EYESHADOW_STRENGTH = "initial_eyeshadow_strength"
        private const val EXTRA_SHOW_EYESHADOW_STRENGTH_CONTROL = "show_eyeshadow_strength_control"
        private const val EXTRA_SHOW_WHITEN_STRENGTH_CONTROL = "show_whiten_strength_control"
        private const val EXTRA_SHOW_BRIGHTEN_STRENGTH_CONTROL = "show_brighten_strength_control"
        private const val EXTRA_SHOW_BLACK_CIRCLE_STRENGTH_CONTROL = "show_black_circle_strength_control"
        private const val EXTRA_SHOW_BIG_EYE_STRENGTH_CONTROL = "show_big_eye_strength_control"
        private const val EXTRA_SHOW_SLIM_FACE_STRENGTH_CONTROL = "show_slim_face_strength_control"
        private const val EXTRA_SHOW_LIPSTICK_STRENGTH_CONTROL = "show_lipstick_strength_control"
        private const val EXTRA_SHOW_BLUSH_STRENGTH_CONTROL = "show_blush_strength_control"
        private const val EXTRA_SHOW_BLUSH_RANGE_CONTROL = "show_blush_range_control"
        private const val EXTRA_SHOW_BLUR_STRENGTH_CONTROL = "show_blur_strength_control"
        private const val EXTRA_SHOW_WARMTH_STRENGTH_CONTROL = "show_warmth_strength_control"
        private const val EXTRA_SHOW_SATURATION_STRENGTH_CONTROL = "show_saturation_strength_control"
        private const val DEFAULT_FRAGMENT_SHADER_ASSET = "main.frag"
        private const val WHITEN_STRENGTH_MIN = 0f
        private const val WHITEN_STRENGTH_MAX = 0.15f
        private const val WHITEN_STRENGTH_STEP = 0.01f
        private const val WHITEN_STRENGTH_PROGRESS_MAX = 15
        private const val DEFAULT_WHITEN_STRENGTH = 0f
        private const val BRIGHTEN_STRENGTH_MIN = 0f
        private const val BRIGHTEN_STRENGTH_MAX = 1f
        private const val BRIGHTEN_STRENGTH_STEP = 0.01f
        private const val BRIGHTEN_STRENGTH_PROGRESS_MAX = 100
        private const val DEFAULT_BRIGHTEN_STRENGTH = 0f
        private const val BLACK_CIRCLE_STRENGTH_MIN = 0f
        private const val BLACK_CIRCLE_STRENGTH_MAX = 0.15f
        private const val BLACK_CIRCLE_STRENGTH_STEP = 0.01f
        private const val BLACK_CIRCLE_STRENGTH_PROGRESS_MAX = 15
        private const val DEFAULT_BLACK_CIRCLE_STRENGTH = 0f
        private const val BIG_EYE_STRENGTH_MIN = 0f
        private const val SLIM_FACE_STRENGTH_MIN = 0f
        private const val BIG_EYE_STRENGTH_MAX = 0.15f
        private const val SLIM_FACE_STRENGTH_MAX = 0.05f
        private const val BIG_EYE_STRENGTH_STEP = 0.005f
        private const val SLIM_FACE_STRENGTH_STEP = 0.005f
        private const val BIG_EYE_STRENGTH_PROGRESS_MAX = 30
        private const val SLIM_FACE_STRENGTH_PROGRESS_MAX = 10
        private const val DEFAULT_BIG_EYE_STRENGTH = 0f
        private const val DEFAULT_SLIM_FACE_STRENGTH = 0f
        private const val LIPSTICK_STRENGTH_MIN = 0f
        private const val LIPSTICK_STRENGTH_MAX = 0.5f
        private const val LIPSTICK_STRENGTH_STEP = 0.01f
        private const val LIPSTICK_STRENGTH_PROGRESS_MAX = 50
        private const val DEFAULT_LIPSTICK_STRENGTH = 0f
        // 腮红初始关闭，允许以 0.01 步长调节到 0.30。
        private const val BLUSH_STRENGTH_MIN = 0f
        private const val BLUSH_STRENGTH_MAX = 0.3f
        private const val BLUSH_STRENGTH_STEP = 0.01f
        private const val BLUSH_STRENGTH_PROGRESS_MAX = 30
        private const val DEFAULT_BLUSH_STRENGTH = 0f
        // 范围表示满权重区域的大小，默认最小值 0.40 对应淡出起点 0.40。
        private const val BLUSH_RANGE_MIN = 0.4f
        private const val BLUSH_RANGE_MAX = 1f
        private const val BLUSH_RANGE_STEP = 0.01f
        private const val BLUSH_RANGE_PROGRESS_MAX = 60
        private const val DEFAULT_BLUSH_RANGE = 0.4f
        // 眼影默认保持当前完整效果，滑条允许以 0.01 步长减弱至原图。
        private const val EYESHADOW_STRENGTH_MIN = 0f
        private const val EYESHADOW_STRENGTH_MAX = 1f
        private const val EYESHADOW_STRENGTH_STEP = 0.01f
        private const val EYESHADOW_STRENGTH_PROGRESS_MAX = 100
        private const val DEFAULT_EYESHADOW_STRENGTH = 1f
        private const val BLUR_STRENGTH_MIN = 0f
        private const val BLUR_STRENGTH_MAX = 1f
        private const val BLUR_STRENGTH_STEP = 0.01f
        private const val BLUR_STRENGTH_PROGRESS_MAX = 100
        private const val BLUR_STRENGTH_DEFAULT_PROGRESS = 0
        private const val DEFAULT_BLUR_STRENGTH = 0f
        private const val WARMTH_STRENGTH_MIN = 0f
        private const val WARMTH_STRENGTH_MAX = 1f
        private const val WARMTH_STRENGTH_STEP = 0.01f
        private const val WARMTH_STRENGTH_PROGRESS_MAX = 100
        private const val WARMTH_STRENGTH_DEFAULT_PROGRESS = 0
        private const val DEFAULT_WARMTH_STRENGTH = 0f
        private const val SATURATION_STRENGTH_MIN = 0f
        private const val SATURATION_STRENGTH_MAX = 0.3f
        private const val SATURATION_STRENGTH_STEP = 0.01f
        private const val SATURATION_STRENGTH_PROGRESS_MAX = 30
        private const val SATURATION_STRENGTH_DEFAULT_PROGRESS = 0
        private const val DEFAULT_SATURATION_STRENGTH = 0f
        private const val CONTROL_PANEL_ANIMATION_DURATION_MS = 220L
        private const val EXPAND_BUTTON_ENTER_OFFSET_DP = 12

        /** 统一构造跳转参数，避免调用方拼错 Intent extra。 */
        fun createIntent(
            context: Context,
            fragmentShaderAsset: String,
            demoTitle: String,
            initialWhitenStrength: Float,
            initialBrightenStrength: Float,
            initialBlackCircleStrength: Float,
            initialBigEyeStrength: Float,
            initialSlimFaceStrength: Float,
            initialLipstickStrength: Float,
            showWhitenStrengthControl: Boolean,
            showBrightenStrengthControl: Boolean,
            showBlackCircleStrengthControl: Boolean,
            showBigEyeStrengthControl: Boolean,
            showSlimFaceStrengthControl: Boolean,
            showLipstickStrengthControl: Boolean,
            showBlurStrengthControl: Boolean,
            showWarmthStrengthControl: Boolean,
            showSaturationStrengthControl: Boolean,
            // 腮红独立配置；省略时不影响已有 Demo。
            initialBlushStrength: Float = DEFAULT_BLUSH_STRENGTH,
            showBlushStrengthControl: Boolean = false,
            // 已有 Demo 默认不展示腮红范围控件。
            initialBlushRange: Float = DEFAULT_BLUSH_RANGE,
            showBlushRangeControl: Boolean = false,
            // 眼影使用独立强度，已有 Demo 默认不展示此滑条。
            initialEyeshadowStrength: Float = DEFAULT_EYESHADOW_STRENGTH,
            showEyeshadowStrengthControl: Boolean = false,
        ): Intent = Intent(context, ShaderDemoActivity::class.java).apply {
            putExtra(EXTRA_FRAGMENT_SHADER_ASSET, fragmentShaderAsset)
            putExtra(EXTRA_DEMO_TITLE, demoTitle)
            putExtra(EXTRA_INITIAL_WHITEN_STRENGTH, initialWhitenStrength)
            putExtra(EXTRA_INITIAL_BRIGHTEN_STRENGTH, initialBrightenStrength)
            putExtra(EXTRA_INITIAL_BLACK_CIRCLE_STRENGTH, initialBlackCircleStrength)
            putExtra(EXTRA_INITIAL_BIG_EYE_STRENGTH, initialBigEyeStrength)
            putExtra(EXTRA_INITIAL_SLIM_FACE_STRENGTH, initialSlimFaceStrength)
            putExtra(EXTRA_INITIAL_LIPSTICK_STRENGTH, initialLipstickStrength)
            putExtra(EXTRA_SHOW_WHITEN_STRENGTH_CONTROL, showWhitenStrengthControl)
            putExtra(EXTRA_SHOW_BRIGHTEN_STRENGTH_CONTROL, showBrightenStrengthControl)
            putExtra(EXTRA_SHOW_BLACK_CIRCLE_STRENGTH_CONTROL, showBlackCircleStrengthControl)
            putExtra(EXTRA_SHOW_BIG_EYE_STRENGTH_CONTROL, showBigEyeStrengthControl)
            putExtra(EXTRA_SHOW_SLIM_FACE_STRENGTH_CONTROL, showSlimFaceStrengthControl)
            putExtra(EXTRA_SHOW_LIPSTICK_STRENGTH_CONTROL, showLipstickStrengthControl)
            putExtra(EXTRA_SHOW_BLUR_STRENGTH_CONTROL, showBlurStrengthControl)
            putExtra(EXTRA_SHOW_WARMTH_STRENGTH_CONTROL, showWarmthStrengthControl)
            putExtra(EXTRA_SHOW_SATURATION_STRENGTH_CONTROL, showSaturationStrengthControl)
            putExtra(EXTRA_INITIAL_BLUSH_STRENGTH, initialBlushStrength)
            putExtra(EXTRA_SHOW_BLUSH_STRENGTH_CONTROL, showBlushStrengthControl)
            putExtra(EXTRA_INITIAL_BLUSH_RANGE, initialBlushRange)
            putExtra(EXTRA_SHOW_BLUSH_RANGE_CONTROL, showBlushRangeControl)
            // 将眼影的初值和展示开关传到练习页。
            putExtra(EXTRA_INITIAL_EYESHADOW_STRENGTH, initialEyeshadowStrength)
            putExtra(EXTRA_SHOW_EYESHADOW_STRENGTH_CONTROL, showEyeshadowStrengthControl)
        }
    }
}
