package com.xjtu.toolbox.demo

import com.xjtu.toolbox.hello.HelloProfile
import com.xjtu.toolbox.profile.StudentFieldLevel
import com.xjtu.toolbox.profile.StudentInfoField
import com.xjtu.toolbox.profile.StudentInfoPart
import com.xjtu.toolbox.profile.StudentInfoDoc

/**
 * app 端的演示假数据（#843）：hello 学籍档案与 ss 资料卡（基本信息/家庭成员/教育经历）。
 * 小岱的 `student_info` 工具经 [StudentInfoSource.fetch] 走同一份，口径一致。
 */
internal object DummyProfile {

    /** hello 学籍档案（「我的」页学籍卡上半部分）。 */
    internal val hello = HelloProfile(
        name = DummyStudent.NAME,
        sno = DummyStudent.STUDENT_NO,
        sex = 1,
        birthdate = "2008-04-12",
        grade = 2026,
        campusName = "兴庆校区",
        academyName = "彭康书院",
        departmentName = "计算机学院",
        professionName = "计算机科学与技术",
        className = "计算机2601",
        schoolingLen = 4,
        enterSchoolDate = "2026-08-28",
        cardId = "990012345678",
        counselorName = "李文",
        counselorPhone = "029-82668000",
        counselorOffice = "彭康书院 217",
        fetchedAt = 0L,
    )

    /** 家庭成员一行：[i] 是行序号（进字段码），其余为展示值。整栏按敏感处理。 */
    private fun member(i: Int, name: String, relation: String, phone: String, employer: String) = listOf(
        StudentInfoField("姓名", "JTCY${i}_XM", name, StudentFieldLevel.SENSITIVE),
        StudentInfoField("关系", "JTCY${i}_GX", relation, StudentFieldLevel.SENSITIVE),
        StudentInfoField("联系电话", "JTCY${i}_DH", phone, StudentFieldLevel.SENSITIVE),
        StudentInfoField("工作单位", "JTCY${i}_DW", employer, StudentFieldLevel.SENSITIVE),
    )

    /** 教育经历一行：[i] 是行序号（进字段码）。整栏按敏感处理。 */
    private fun education(i: Int, stage: String, school: String, span: String) = listOf(
        StudentInfoField("阶段", "JYJL${i}_JD", stage, StudentFieldLevel.SENSITIVE),
        StudentInfoField("学校", "JYJL${i}_XX", school, StudentFieldLevel.SENSITIVE),
        StudentInfoField("起止时间", "JYJL${i}_QZ", span, StudentFieldLevel.SENSITIVE),
    )

    /** ss 资料卡：基本信息 / 家庭成员 / 教育经历，字段分级同真数据。 */
    internal val studentInfo = StudentInfoDoc(
        parts = listOf(
            StudentInfoPart(
                title = "基本信息",
                rows = listOf(
                    listOf(
                        StudentInfoField("姓名", "XM", DummyStudent.NAME, StudentFieldLevel.PUBLIC),
                        StudentInfoField("学号", "XH", DummyStudent.STUDENT_NO, StudentFieldLevel.PERSONAL),
                        StudentInfoField("学院", "XY", "计算机学院", StudentFieldLevel.PUBLIC),
                        StudentInfoField("专业", "ZY", "计算机科学与技术", StudentFieldLevel.PUBLIC),
                        StudentInfoField("年级", "NJ", "2026 级", StudentFieldLevel.PUBLIC),
                        StudentInfoField("公民身份号码", "SFZH", "610102200804120019", StudentFieldLevel.PERSONAL),
                        StudentInfoField("出生日期", "CSRQ", "2008-04-12", StudentFieldLevel.PERSONAL),
                        StudentInfoField("政治面貌", "ZZMM", "共青团员", StudentFieldLevel.PUBLIC),
                        StudentInfoField("籍贯", "JG", "陕西省西安市", StudentFieldLevel.PERSONAL),
                    ),
                ),
                restricted = false,
            ),
            StudentInfoPart(
                title = "家庭成员",
                rows = listOf(
                    member(1, "小岱爸爸", "父亲", "138-1234-5678", "西安某科技有限公司"),
                    member(2, "小岱妈妈", "母亲", "139-8765-4321", "西安某大学附属中学"),
                ),
                restricted = true,
            ),
            StudentInfoPart(
                title = "教育经历",
                rows = listOf(
                    education(1, "高中", "西安市铁一中学", "2023.09 - 2026.06"),
                    education(2, "初中", "西安市铁一中学（初中部）", "2020.09 - 2023.06"),
                ),
                restricted = true,
            ),
        ),
    )
}
