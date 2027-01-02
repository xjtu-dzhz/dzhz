import com.android.build.api.instrumentation.FramesComputationMode
import com.android.build.api.instrumentation.InstrumentationScope
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * 给安卓包里的 Compose 打构建期补丁，只收上游还没进正式版的修复，一个补丁一个文件。
 * 每个补丁都认死目标方法，对不上就让构建失败；升级 Compose 时逐个复查，上游修好的删掉。
 */
class ComposePatchesPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.plugins.withId("com.android.application") {
            target.extensions.getByType(ApplicationAndroidComponentsExtension::class.java).onVariants { variant ->
                // components 含 variant 本身与单元测试等嵌套组件，测试里跑的也是打过补丁的 Compose
                variant.components.forEach { component ->
                    component.instrumentation.transformClassesWith(
                        ComposeLookaheadPatch::class.java,
                        InstrumentationScope.ALL,
                    ) {}
                    component.instrumentation.transformClassesWith(
                        ComposeNodeCountPatch::class.java,
                        InstrumentationScope.ALL,
                    ) {}
                    component.instrumentation.setAsmFramesComputationMode(
                        FramesComputationMode.COMPUTE_FRAMES_FOR_INSTRUMENTED_METHODS,
                    )
                }
            }
        }
    }
}
