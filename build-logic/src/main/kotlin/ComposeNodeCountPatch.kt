import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.InstrumentationParameters
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Label
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

/**
 * 给 Compose Runtime 打的构建期补丁（#1567，b/569219194）。
 *
 * `GapComposer.updateNodeCountOverrides` 从变化的组往上改子节点数，到节点组为止；但它先改了待处理的计数，
 * 才判断这一组是不是节点，于是把节点内部的增减也算到了外层。之后按算错的位置插入，抛出数组越界。
 * 循环里画了内容再提前 `return`、后面的容器子项个数又会变时就会碰上。
 *
 * 上游的修复（https://android-review.googlesource.com/4394785，1.14.0-alpha01 起）把这个判断提到改待处理计数之前，
 * 这里照做：`updateNodeCount` 之后加一句 `if (current >= 0 && reader.isNode(current)) return`。
 * 循环后面没有别的语句，`return` 与上游的 `break` 等价。
 *
 * 只认 Compose Runtime 1.13.x 的字节码，对不上就让构建失败。升到 1.14 后删掉本文件和 [ComposePatchesPlugin] 里的登记。
 */
abstract class ComposeNodeCountPatch : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun isInstrumentable(classData: ClassData): Boolean = classData.className == TARGET

    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor): ClassVisitor =
        PatchVisitor(nextClassVisitor)

    private class PatchVisitor(next: ClassVisitor) : ClassVisitor(Opcodes.ASM9, next) {
        private var patched = 0

        override fun visitMethod(
            access: Int,
            name: String,
            descriptor: String,
            signature: String?,
            exceptions: Array<out String>?,
        ): MethodVisitor {
            val mv = super.visitMethod(access, name, descriptor, signature, exceptions)
            if (name != "updateNodeCountOverrides" || descriptor != "(II)V") return mv
            return object : MethodVisitor(Opcodes.ASM9, mv) {
                // 调用 updateNodeCount(current, count) 前依次压入这两个局部变量
                private var current = -1
                private var count = -1

                override fun visitVarInsn(opcode: Int, varIndex: Int) {
                    super.visitVarInsn(opcode, varIndex)
                    if (opcode == Opcodes.ILOAD) {
                        current = count
                        count = varIndex
                    }
                }

                override fun visitMethodInsn(
                    opcode: Int,
                    owner: String,
                    name: String,
                    descriptor: String,
                    isInterface: Boolean,
                ) {
                    super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
                    if (owner != OWNER || name != "updateNodeCount" || descriptor != "(II)V") return
                    patched++
                    val proceed = Label()
                    mv.visitVarInsn(Opcodes.ILOAD, current)
                    mv.visitJumpInsn(Opcodes.IFLT, proceed)
                    mv.visitVarInsn(Opcodes.ALOAD, 0)
                    mv.visitFieldInsn(Opcodes.GETFIELD, OWNER, "reader", "L$READER;")
                    mv.visitVarInsn(Opcodes.ILOAD, current)
                    mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, READER, "isNode", "(I)Z", false)
                    mv.visitJumpInsn(Opcodes.IFEQ, proceed)
                    mv.visitInsn(Opcodes.RETURN)
                    mv.visitLabel(proceed)
                }
            }
        }

        override fun visitEnd() {
            check(patched == 1) {
                "ComposeNodeCountPatch（#1567）：$TARGET 的 updateNodeCountOverrides 与 Compose Runtime 1.13 不一致" +
                    "（命中 $patched 处）。升级 Compose 后请确认上游是否已修复，已修复就删掉这个补丁，否则按新字节码调整。"
            }
            super.visitEnd()
        }
    }

    private companion object {
        const val TARGET = "androidx.compose.runtime.GapComposer"
        const val OWNER = "androidx/compose/runtime/GapComposer"
        const val READER = "androidx/compose/runtime/composer/gapbuffer/SlotReader"
    }
}
