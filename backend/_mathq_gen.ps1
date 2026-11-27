# =====================================================================
# _mathq_gen.ps1 —— 可复用数学测试题生成器（V2.11 测试数据规范化）
# 原则：题目模板 + 受约束随机参数 + 程序计算答案，不拼接随机字符。
# 覆盖：四则运算、分数与百分数、一元一次方程、二元一次方程组、
#       一元二次方程、三角形/矩形周长面积、简单概率统计。
# 题型：单选(SINGLE_CHOICE)、判断(TRUE_FALSE)、填空(FILL_BLANK)、简答(SHORT_ANSWER)。
# 随机种子固定（默认 20261103），同种子生成完全一致的题目，便于复现失败。
# 输出结构适配题库接口 POST /api/v1/questions（QuestionSaveRequest）。
# 用法：. ._mathq_gen.ps1; $qs = New-MathQuestionSet -Seed 20261103 -CountPerType 1
# =====================================================================

## 固定种子的整数随机（受约束区间由调用方给定）
function script:Get-RandInt([int]$Min, [int]$Max) {
    return Get-Random -Minimum $Min -Maximum ($Max + 1)
}

## 最大公约数（用于分数约分）
function script:Get-Gcd([int]$a, [int]$b) {
    while ($b -ne 0) { $t = $b; $b = $a % $b; $a = $t }
    return [Math]::Abs($a)
}

## 生成 a/b 的最简分数文本
function script:Get-FractionText([int]$a, [int]$b) {
    $g = Get-Gcd $a $b
    $n = $a / $g; $d = $b / $g
    if ($d -eq 1) { return "$n" }
    return "$n/$d"
}

## 单选题构造：正确答案 + 干扰项去重，随机安放正确位置，返回 options/answer
function script:New-ChoiceOptions([string]$correct, [string[]]$distractors) {
    $pool = New-Object System.Collections.Generic.List[string]
    $pool.Add($correct)
    foreach ($d in $distractors) {
        if ($pool -notcontains $d -and $pool.Count -lt 4) { $pool.Add($d) }
    }
    # 干扰项不足时按规则补足（保持与正确答案可区分）
    $i = 1
    while ($pool.Count -lt 4) {
        $extra = "$correct" + [string]$i
        if ($pool -notcontains $extra) { $pool.Add($extra) }
        $i++
    }
    $opts = $pool.ToArray()
    # 随机打乱（种子流内可复现）
    for ($j = $opts.Count - 1; $j -gt 0; $j--) {
        $k = Get-RandInt 0 $j
        $t2 = $opts[$j]; $opts[$j] = $opts[$k]; $opts[$k] = $t2
    }
    $letters = @('A', 'B', 'C', 'D')
    $options = @()
    for ($j = 0; $j -lt 4; $j++) { $options += @{ key = $letters[$j]; content = $opts[$j] } }
    $ansIdx = [array]::IndexOf($opts, $correct)
    return @{ options = $options; answer = $letters[$ansIdx] }
}

## 题目基架（字段适配 QuestionSaveRequest）
function script:New-Question([string]$Type, [string]$Stem, $Options, [string]$Answer, [string]$Explanation, [int]$Difficulty, [string]$KnowledgeName) {
    # 客观题（单选/判断/填空）规则判分为去空白精确比对，answer 必须是纯标准答案；
    # 解析单独放 analysis 字段（不入库，测试报告/AI 出题母题用）。
    # 简答题走 AI 批改，解析并入 answer 供模型参考。
    $fullAnswer = $Answer
    if ($Type -eq 'SHORT_ANSWER' -and $Explanation) { $fullAnswer = "$Answer。解析：$Explanation" }
    return @{
        subject      = '数学'
        questionType = $Type
        stem         = $Stem
        options      = $Options
        answer       = $fullAnswer
        difficulty   = $Difficulty
        knowledgeIds = @()
        visibility   = 'PRIVATE'
        analysis     = $Explanation        # 解析（测试断言与报告用）
        knowledge    = $KnowledgeName      # 知识点名称（报告用，接口用 knowledgeIds）
        expected     = $Answer             # 程序计算出的标准答案（测试作答与断言用）
    }
}

## 1. 四则运算（两步，填空）：a×b+c 或 a×b−c
function New-CalcQuestion {
    $a = Get-RandInt 3 12; $b = Get-RandInt 3 9; $c = Get-RandInt 5 40
    if (Get-RandInt 0 1 -eq 0) {
        $v = $a * $b + $c
        return New-Question 'FILL_BLANK' "计算：$a × $b + $c = ？（写出计算结果）" $null "$v" "先算乘法 $a × $b = $($a * $b)，再加 $c 得 $v。" 1 '四则运算'
    } else {
        $v = $a * $b - $c
        return New-Question 'FILL_BLANK' "计算：$a × $b − $c = ？（写出计算结果）" $null "$v" "先算乘法 $a × $b = $($a * $b)，再减 $c 得 $v。" 1 '四则运算'
    }
}

## 2. 分数与百分数（判断）：百分数化为最简分数，随机构造真/假命题
function New-PercentQuestion {
    $denoms = @(4, 5, 8, 20, 25)
    $d = $denoms[(Get-RandInt 0 ($denoms.Count - 1))]
    $num = Get-RandInt 1 ($d - 1)
    $percent = [int](100 * $num / $d)
    $frac = Get-FractionText $num $d
    $makeTrue = (Get-RandInt 0 1 -eq 0)
    if ($makeTrue) {
        return New-Question 'TRUE_FALSE' "判断：$percent% 化为最简分数是 $frac。（正确填「对」，错误填「错」）" $null '对' "$percent% = $num/$d = $frac。" 1 '分数与百分数'
    } else {
        # 构造错误命题：同分母但分子不同（合理但错误的分数）
        $num2 = $num
        while ($num2 -eq $num -or $num2 -lt 1) { $num2 = Get-RandInt 1 ($d - 1) }
        $frac2 = Get-FractionText $num2 $d
        if ($frac2 -eq $frac) { $num2 = $num + 1; $frac2 = Get-FractionText $num2 $d }
        return New-Question 'TRUE_FALSE' "判断：$percent% 化为最简分数是 $frac2。（正确填「对」，错误填「错」）" $null '错' "$percent% 应为 $frac，而不是 $frac2。" 1 '分数与百分数'
    }
}

## 3. 一元一次方程（填空）：ax + b = c，保证整数解（用户示例模板）
function New-LinearQuestion {
    $x = Get-RandInt 2 12; $a = Get-RandInt 2 9; $b = Get-RandInt 3 20
    $c = $a * $x + $b
    return New-Question 'FILL_BLANK' "解方程：$($a)x + $b = $c。（写出 x 的值）" $null "x = $x" "两边同时减去 $b，得 $($a)x = $($a * $x)；两边同时除以 $a，得 x = $x。" 2 '一元一次方程'
}

## 3b. 一元一次方程（简答，要求写过程——AI 批改三态测试用）
function New-LinearShortQuestion {
    $x = Get-RandInt 2 12; $a = Get-RandInt 2 9; $b = Get-RandInt 3 20
    $c = $a * $x + $b
    return New-Question 'SHORT_ANSWER' "解方程并写出主要求解过程：$($a)x + $b = $c。" $null "x = $x" "两边同时减去 $b，得 $($a)x = $($a * $x)；两边同时除以 $a，得 x = $x。" 2 '一元一次方程'
}

## 4. 二元一次方程组（简答）：x+y=s, x−y=d（s、d 同奇偶保证整数解）
function New-LinearSystemQuestion {
    $x = Get-RandInt 3 15; $y = Get-RandInt 2 ($x - 1)
    $s = $x + $y; $d = $x - $y
    return New-Question 'SHORT_ANSWER' "解方程组：x + y = $s，x − y = $d。（写出 x、y 的值及主要过程）" $null "x = $x，y = $y" "两式相加得 2x = $s，x = $x；代入 x + y = $s 得 y = $y。" 3 '二元一次方程组'
}

## 5. 一元二次方程（单选）：x^2+px+q=0，整数根因式分解
function New-QuadraticQuestion {
    $r1 = Get-RandInt -9 9; $r2 = Get-RandInt -9 9
    if ($r1 -eq $r2) { $r2 = $r1 + 1 }
    $p = -($r1 + $r2); $q = $r1 * $r2
    # 按符号拼出规范方程文本（系数为 0 时省略该项）
    $pPart = ''
    if ($p -gt 0) { $pPart = " + $($p)x" } elseif ($p -lt 0) { $pPart = " − $([Math]::Abs($p))x" }
    $qPart = ''
    if ($q -gt 0) { $qPart = " + $q" } elseif ($q -lt 0) { $qPart = " − $([Math]::Abs($q))" }
    $correct = "x₁ = $r1，x₂ = $r2"
    $dis = @(
        "x₁ = $($r1 + 1)，x₂ = $($r2 - 1)",
        "x₁ = $(-$r1)，x₂ = $(-$r2)",
        "x₁ = $($r2)，x₂ = $($r1 + $r2)"
    )
    $ch = New-ChoiceOptions $correct $dis
    return New-Question 'SINGLE_CHOICE' "方程 x²$($pPart)$($qPart) = 0 的两个根是（　）。" $ch.options $ch.answer "由根与系数关系：两根之和 = $(-$p) = $($r1 + $r2)，两根之积 = $q = $($r1 * $r2)，故两根为 $r1 和 $r2。" 3 '一元二次方程'
}

## 6. 几何（填空）：矩形周长/面积 或 三角形面积
function New-GeometryQuestion {
    if (Get-RandInt 0 1 -eq 0) {
        $l = Get-RandInt 5 20; $w = Get-RandInt 3 ($l - 1)
        $area = $l * $w; $peri = 2 * ($l + $w)
        if (Get-RandInt 0 1 -eq 0) {
            return New-Question 'FILL_BLANK' "一个矩形的长为 $l 厘米，宽为 $w 厘米，它的面积是多少平方厘米？" $null "$area" "矩形面积 = 长 × 宽 = $l × $w = $area（平方厘米）。" 1 '矩形周长与面积'
        } else {
            return New-Question 'FILL_BLANK' "一个矩形的长为 $l 厘米，宽为 $w 厘米，它的周长是多少厘米？" $null "$peri" "矩形周长 = (长 + 宽) × 2 = ($l + $w) × 2 = $peri（厘米）。" 1 '矩形周长与面积'
        }
    } else {
        $base = Get-RandInt 4 16; $h = Get-RandInt 3 12
        # 保证面积为偶数便于整除表述
        if (( $base * $h ) % 2 -ne 0) { $h = $h + 1 }
        $area = $base * $h / 2
        return New-Question 'FILL_BLANK' "一个三角形的底为 $base 厘米，高为 $h 厘米，它的面积是多少平方厘米？" $null "$area" "三角形面积 = 底 × 高 ÷ 2 = $base × $h ÷ 2 = $area（平方厘米）。" 2 '三角形面积'
    }
}

## 7. 简单概率（单选）：袋中球，等可能事件
function New-ProbabilityQuestion {
    $red = Get-RandInt 2 6; $white = Get-RandInt 2 6
    if ($white -eq $red) { $white = $white + 1 }   # 避免红白同数导致干扰项与正确答案重复
    $total = $red + $white
    $correct = Get-FractionText $red $total
    $dis = @(
        (Get-FractionText $white $total),
        (Get-FractionText $red $white),
        (Get-FractionText ($red + 1) ($total + 1))
    )
    $ch = New-ChoiceOptions $correct $dis
    return New-Question 'SINGLE_CHOICE' "袋中有 $red 个红球和 $white 个白球，除颜色外完全相同。从中任意摸出 1 个球，摸到红球的概率是（　）。" $ch.options $ch.answer "红球 $red 个，总数 $($red + $white) 个，故 P(红) = $red/$total = $correct。" 2 '简单概率'
}

## 生成一组覆盖全部类型的题目集（每类 CountPerType 道）
function New-MathQuestionSet([int]$Seed = 20261103, [int]$CountPerType = 1) {
    $null = Get-Random -SetSeed $Seed   # 固定随机种子，保证可复现
    $set = @()
    for ($i = 0; $i -lt $CountPerType; $i++) {
        $set += New-CalcQuestion
        $set += New-PercentQuestion
        $set += New-LinearQuestion
        $set += New-LinearShortQuestion
        $set += New-LinearSystemQuestion
        $set += New-QuadraticQuestion
        $set += New-GeometryQuestion
        $set += New-ProbabilityQuestion
    }
    return $set
}
