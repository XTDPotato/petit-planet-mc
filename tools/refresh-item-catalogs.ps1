param(
    [string]$OutputRoot = (Join-Path (Split-Path -Parent $PSScriptRoot) '物品图鉴')
)

$ErrorActionPreference = 'Stop'
$baseUrl = 'https://xbgd.pid.im'
$catalogs = @(
    @{ Route = '/furniture/page/all/'; File = '家具与装饰.md'; Title = '家具与装饰'; Intro = '家园家具、功能设施、摆件和其他建设物品。' },
    @{ Route = '/appearance/page/all/'; File = '服饰与工具外观.md'; Title = '服饰与工具外观'; Intro = '服饰、发型、穿戴物与工具外观。' },
    @{ Route = '/gardening/crops/'; File = '作物.md'; Title = '作物'; Intro = '可种植作物及图鉴中记录的类别、属性、配方和获取方式。' },
    @{ Route = '/gardening/flowers/'; File = '花卉.md'; Title = '花卉'; Intro = '花株、花色及花卉相关条目。' },
    @{ Route = '/gardening/cultivation/'; File = '种植培育物品.md'; Title = '种植培育物品'; Intro = '种植、育种和园艺相关的设施或材料。' },
    @{ Route = '/gathering/'; File = '采集与材料.md'; Title = '采集与材料'; Intro = '采集资源、材料、环境对象及相关条目。' },
    @{ Route = '/cooking/'; File = '菜肴与烹饪.md'; Title = '菜肴与烹饪'; Intro = '料理、食谱和烹饪相关物品。' },
    @{ Route = '/creatures/?now=1'; File = '动物与生物.md'; Title = '动物与生物'; Intro = '动物、生物及可观察/收集的生态条目。' },
    @{ Route = '/building-blueprints/'; File = '建筑图纸.md'; Title = '建筑图纸'; Intro = '建筑蓝图及图鉴记录的制作/获取信息。' },
    @{ Route = '/design-cards/'; File = '创想卡.md'; Title = '创想卡'; Intro = '创想卡及其记录属性。' },
    @{ Route = '/ground-designs/'; File = '路面与印花.md'; Title = '路面与印花'; Intro = '路面、地板、印花和地面装饰。' },
    @{ Route = '/planet-decorations/'; File = '星球装饰.md'; Title = '星球装饰'; Intro = '星球环境装饰和露卡相关外观条目。' },
    @{ Route = '/shop/'; File = '商店商品.md'; Title = '商店商品'; Intro = '格连商店记录的商品和获取信息。' },
    @{ Route = '/bazaar-shop/'; File = '街市商品.md'; Title = '街市商品'; Intro = '街市商店记录的商品和获取信息。' },
    @{ Route = '/gift-boxes/'; File = '礼包.md'; Title = '礼包'; Intro = '礼包及其公开内容记录。' },
    @{ Route = '/actions/'; File = '动作.md'; Title = '动作'; Intro = '动作类内容条目。' }
)

function Get-AttributeValue([string]$Tag, [string]$Name) {
    $pattern = '(?i)(?:^|\s)' + [regex]::Escape($Name) + '="([^"]*)"'
    $match = [regex]::Match($Tag, $pattern)
    if (-not $match.Success) { return '' }
    return [System.Net.WebUtility]::HtmlDecode($match.Groups[1].Value)
}

function Get-PlainText([string]$Html) {
    $text = [regex]::Replace($Html, '(?is)<(script|style)\b.*?</\1>', ' ')
    $text = [regex]::Replace($text, '(?s)<[^>]+>', ' ')
    $text = [System.Net.WebUtility]::HtmlDecode($text)
    return [regex]::Replace($text, '\s+', ' ').Trim()
}

$wikiInfoCache = @{}
function Get-BwikiItemInfo([string]$Name) {
    if ($wikiInfoCache.ContainsKey($Name)) { return $wikiInfoCache[$Name] }

    $result = [pscustomobject]@{ IconUrl = ''; Description = ''; Materials = ''; Acquisition = '' }
    try {
        $page = [uri]::EscapeDataString($Name)
        $apiUrl = 'https://wiki.biligame.com/xbgd/api.php?action=parse&page=' + $page + '&prop=wikitext%7Ctext&format=json'
        $parsed = (Invoke-RestMethod -Uri $apiUrl -TimeoutSec 25).parse
        $wikitext = $parsed.wikitext.'*'
        $html = $parsed.text.'*'

        $descriptionMatch = [regex]::Match($wikitext, '(?is)<b>[^<]*</b>\s*[·•]\s*([^<\r\n]+)')
        if ($descriptionMatch.Success) { $result.Description = (Get-PlainText $descriptionMatch.Groups[1].Value) }

        $materialsMatch = [regex]::Match($wikitext, '(?im)^\|\s*(?:配方|材料)\s*\|\|\s*([^\r\n|]+)')
        if ($materialsMatch.Success) { $result.Materials = (Get-PlainText $materialsMatch.Groups[1].Value) }

        $acquireMatch = [regex]::Match($wikitext, '(?im)^\|\s*获取方式\s*\|\|\s*([^\r\n|]+)')
        if ($acquireMatch.Success) { $result.Acquisition = (Get-PlainText $acquireMatch.Groups[1].Value) }

        $imageTags = [regex]::Matches($html, '(?is)<img\b[^>]*>')
        foreach ($imageTag in $imageTags) {
            $tag = $imageTag.Value
            $alt = Get-AttributeValue $tag 'alt'
            if ($alt -and $alt -ne $Name) { continue }
            $srcset = Get-AttributeValue $tag 'srcset'
            $largeImage = [regex]::Match($srcset, '(https?://[^ ]+/72px-[^ ,]+)')
            if ($largeImage.Success) {
                $result.IconUrl = $largeImage.Groups[1].Value
            } else {
                $src = Get-AttributeValue $tag 'src'
                if ($src -match '^https?://') { $result.IconUrl = $src }
            }
            if ($result.IconUrl) { break }
        }
    } catch {
        # Missing or temporarily unavailable item pages remain explicitly marked in the catalog.
    }

    $wikiInfoCache[$Name] = $result
    return $result
}

foreach ($catalog in $catalogs) {
    $response = Invoke-WebRequest -Uri ($baseUrl + $catalog.Route) -TimeoutSec 60
    $cards = [regex]::Matches($response.Content, '(?is)<article class="card wiki-card\b.*?</article>')
    $lines = [System.Collections.Generic.List[string]]::new()
    $lines.Add("# $($catalog.Title)")
    $lines.Add('')
    $lines.Add($catalog.Intro)
    $lines.Add('')
    $sourceLine = '> 数据源：[' + $catalog.Title + ' · 星布谷星笺](' + $baseUrl + $catalog.Route + ')。图标为远程嵌入；本文不下载图片。数据库未提供的游戏内风味描述、配方或获取途径会标为“未提供”，不作推测。'
    $lines.Add($sourceLine)
    $lines.Add('')
    $lines.Add("条目数：$($cards.Count)")
    $lines.Add('')

    if ($cards.Count -eq 0) {
        $lines.Add('这个来源页面没有物品卡片，因此不生成空表。请从 [种植与园艺](../02-种植与园艺.md) 和 [工具操作与获取](../13-工具操作与获取.md) 查看当前整理的种植机制。')
        Set-Content -LiteralPath (Join-Path $OutputRoot $catalog.File) -Value ($lines -join "`n") -Encoding utf8
        Write-Output "$($catalog.File): 0 item cards; wrote source note"
        continue
    }

    $lines.Add('| 图标 | 物品 | 英文名 | 类别 / 标签 / 品质 | 条目描述与属性 | 配方 / 材料 | 获取方式 |')
    $lines.Add('|---|---|---|---|---|---|---|')

    foreach ($cardMatch in $cards) {
        $card = $cardMatch.Value
        $openingTag = [regex]::Match($card, '(?is)^<article\b[^>]*>').Value
        $name = Get-AttributeValue $openingTag 'data-name'
        if (-not $name) {
            $name = Get-PlainText ([regex]::Match($card, '(?is)<strong class="card-title"[^>]*>.*?</strong>').Value)
        }

        $id = Get-AttributeValue $openingTag 'data-id'
        if (-not $name) { $name = "未提供名称（ID $id）" }
        $english = Get-AttributeValue $openingTag 'data-en'
        $group = Get-AttributeValue $openingTag 'data-group'
        $category = Get-AttributeValue $openingTag 'data-category'
        $quality = Get-AttributeValue $openingTag 'data-quality'
        $tag = Get-AttributeValue $openingTag 'data-tag'
        $iconMatch = [regex]::Match($card, '(?is)<img\b[^>]*src="([^"]+)"')
        $iconPath = if ($iconMatch.Success) { $iconMatch.Groups[1].Value } else { '' }
        $iconUrl = if ($iconPath.StartsWith('/')) { $baseUrl + $iconPath } else { $iconPath }
        $wikiInfo = $null
        if (-not $iconUrl -or $catalog.File -eq '采集与材料.md') {
            $wikiInfo = Get-BwikiItemInfo $name
            if (-not $iconUrl) { $iconUrl = $wikiInfo.IconUrl }
        }
        $icon = if ($iconUrl) { "<img src=`"$iconUrl`" width=`"48`" alt=`"$name`">" } else { '来源未提供图标' }

        $tagMarkup = [regex]::Match($card, '(?is)<div class="card-sub-tags"[^>]*>(.*?)</div>').Groups[1].Value
        $propertyText = Get-PlainText $tagMarkup
        if (-not $propertyText) { $propertyText = '来源未提供额外属性' }

        $materialsMarkup = [regex]::Match($card, '(?is)<div class="mat-list"[^>]*>(.*?)</div>').Groups[1].Value
        $materials = Get-PlainText $materialsMarkup
        if (-not $materials -and $wikiInfo -and $wikiInfo.Materials) { $materials = $wikiInfo.Materials }
        if (-not $materials) { $materials = '来源未提供配方/材料' }

        $acquireMarkup = [regex]::Match($card, '(?is)<p class="card-source-line[^>]*>(.*?)</p>').Groups[1].Value
        $acquire = Get-PlainText $acquireMarkup
        if (-not $acquire -and $wikiInfo -and $wikiInfo.Acquisition) { $acquire = $wikiInfo.Acquisition }
        if (-not $acquire -and $propertyText -match '(?i)(?:^|[;；]\s*)来源\s*[:：]?\s*(.+)$') {
            $acquire = '来源：' + $Matches[1].Trim()
        }
        if (-not $acquire -and $propertyText -match '(?i)(街市商店兑换|格连商店购买|商店购买|获取方式待确认)') {
            $acquire = $Matches[1]
        }
        if (-not $acquire) { $acquire = '来源未提供获取方式' }

        $descriptionParts = [System.Collections.Generic.List[string]]::new()
        if ($group) { $descriptionParts.Add("类型：$group") }
        if ($category) { $descriptionParts.Add("子类：$category") }
        if ($tag) { $descriptionParts.Add("标签：$tag") }
        if ($propertyText -ne '来源未提供额外属性') { $descriptionParts.Add($propertyText) }
        if ($wikiInfo -and $wikiInfo.Description) {
            $descriptionParts.Add('Wiki 描述：' + $wikiInfo.Description)
        } else {
            $descriptionParts.Add('未找到独立的游戏内风味描述；以上为公开图鉴类别/属性摘要。')
        }
        $description = $descriptionParts -join '；'

        $fields = @($icon, $name, $(if ($english) { $english } else { '未提供' }), $(($group, $category, $tag, $quality | Where-Object { $_ }) -join ' / '), $description, $materials, $acquire)
        $escaped = foreach ($field in $fields) {
            ([string]$field).Replace('|', '\|').Replace("`r", ' ').Replace("`n", ' ')
        }
        $lines.Add('| ' + ($escaped -join ' | ') + ' |')
    }

    $lines.Add('')
    $lines.Add('## 用于 Mod 前的核对')
    $lines.Add('')
    $lines.Add('- 将物品名称、图标、类别、配方和获取方式与当前正式服逐条对照。')
    $lines.Add('- 条目描述是公开图鉴属性摘要，不等同于原作道具说明文案。')
    $lines.Add('- 图标链接指向星布谷星笺公开图片资源；若资源失效，请从对应来源页核对。')
    Set-Content -LiteralPath (Join-Path $OutputRoot $catalog.File) -Value ($lines -join "`n") -Encoding utf8
    Write-Output "$($catalog.File): $($cards.Count) cards"
}
