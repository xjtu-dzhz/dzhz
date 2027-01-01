package com.xjtu.toolbox.hello

import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 入学年份和学制不随档案缓存清空，也不串账号。 */
class StudentEnrollmentTest {
    private val root = createTempDirectory("enrollment").toFile()
    private val priorRoot = keyValueStoreRootOverride

    @BeforeTest
    fun setUp() {
        keyValueStoreRootOverride = root
    }

    @AfterTest
    fun tearDown() {
        keyValueStoreRootOverride = priorRoot
        root.deleteRecursively()
    }

    @Test
    fun keptPerAccountAndReplacedWhenItChanges() {
        assertNull(StudentEnrollment.held("student-a"))
        StudentEnrollment.keep("student-a", HelloProfile(grade = 2024, schoolingLen = 4))
        assertEquals(StudentEnrollment(2024, 4), StudentEnrollment.held("student-a"))
        assertNull(StudentEnrollment.held("student-b"))

        StudentEnrollment.keep("student-a", HelloProfile(grade = 2028, schoolingLen = 3))
        assertEquals(StudentEnrollment(2028, 3), StudentEnrollment.held("student-a"), "读研后换成新的")
    }

    @Test
    fun incompleteProfileNeitherStoresNorErases() {
        StudentEnrollment.keep("student-a", HelloProfile(grade = 2024))
        assertNull(StudentEnrollment.held("student-a"))
        StudentEnrollment.keep("student-a", HelloProfile(grade = 2024, schoolingLen = 4))
        StudentEnrollment.keep("student-a", HelloProfile())
        assertEquals(StudentEnrollment(2024, 4), StudentEnrollment.held("student-a"))
    }

    @Test
    fun noAccountReadsNothing() {
        StudentEnrollment.keep("", HelloProfile(grade = 2024, schoolingLen = 4))
        assertNull(StudentEnrollment.held(""))
        assertNull(StudentEnrollment.held(null))
    }
}
