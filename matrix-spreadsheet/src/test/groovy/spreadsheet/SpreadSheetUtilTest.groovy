package spreadsheet

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.spreadsheet.SpreadsheetUtil

import java.time.Instant
import java.time.ZoneId

class SpreadSheetUtilTest {

    @Test
    void testLegacyDateTimeFormatterAlias() {
        assertEquals(SpreadsheetUtil.DATE_TIME_FORMATTER, SpreadsheetUtil.dateTimeFormatter)
    }

    @Test
    void testLetterToNumber() {
        assertEquals(1, SpreadsheetUtil.asColumnNumber('A'))
        assertEquals(29, SpreadsheetUtil.asColumnNumber('AC'))
        assertEquals(40, SpreadsheetUtil.asColumnNumber('AN'))
        assertEquals(59, SpreadsheetUtil.asColumnNumber('BG'))
        assertEquals(60, SpreadsheetUtil.asColumnNumber('BH'))
    }

    @Test
    void testNumberToLetter() {
        assertEquals('A', SpreadsheetUtil.asColumnName(1))
        assertEquals('AC', SpreadsheetUtil.asColumnName(29))
        assertEquals('AN', SpreadsheetUtil.asColumnName(40))
        assertEquals('BG', SpreadsheetUtil.asColumnName(59))
        assertEquals('BH', SpreadsheetUtil.asColumnName(60))
    }

    @Test
    void testCreateValidSheetName() {
        // Test basic sanitization
        assertEquals('Sheet1', SpreadsheetUtil.createValidSheetName('Sheet1'))

        // Test invalid characters replaced with space
        assertEquals('A B', SpreadsheetUtil.createValidSheetName('A/B'))
        assertEquals('A B', SpreadsheetUtil.createValidSheetName('A?B'))
        assertEquals('A B', SpreadsheetUtil.createValidSheetName('A*B'))
        assertEquals('A B', SpreadsheetUtil.createValidSheetName('A:B'))
        assertEquals('A B', SpreadsheetUtil.createValidSheetName('A\\B'))
        assertEquals('A B', SpreadsheetUtil.createValidSheetName('A[B'))
        assertEquals('A B', SpreadsheetUtil.createValidSheetName('A]B'))

        // Test max length (31 chars)
        String longName = 'A' * 50
        assertEquals(31, SpreadsheetUtil.createValidSheetName(longName).length())

        // Test null and empty handling
        assertEquals('null', SpreadsheetUtil.createValidSheetName(null))
        assertEquals('empty', SpreadsheetUtil.createValidSheetName(''))
    }

    @Test
    void testCreateUniqueSheetNames() {
        // Test no collisions
        def names = SpreadsheetUtil.createUniqueSheetNames(['Sheet1', 'Sheet2', 'Sheet3'])
        assertEquals(['Sheet1', 'Sheet2', 'Sheet3'], names)

        // Test collision after sanitization (A/B and A?B both become "A B")
        def colliding = SpreadsheetUtil.createUniqueSheetNames(['A/B', 'A?B', 'A*B'])
        assertEquals(3, colliding.size())
        assertEquals('A B', colliding[0])
        assertEquals('A B1', colliding[1])
        assertEquals('A B2', colliding[2])

        // Test duplicate names
        def duplicates = SpreadsheetUtil.createUniqueSheetNames(['Data', 'Data', 'Data'])
        assertEquals(['Data', 'Data1', 'Data2'], duplicates)

        // Test mixed collision scenarios
        def mixed = SpreadsheetUtil.createUniqueSheetNames(['Sheet1', 'Sheet/1', 'Sheet2'])
        assertEquals(3, mixed.size())
        assertTrue(mixed[0] != mixed[1], 'Sanitized names should be unique')
    }

    @Test
    void testCreateUniqueSheetNamesIsCaseInsensitive() {
        assertEquals(['Foo', 'foo1', 'FOO2'], SpreadsheetUtil.createUniqueSheetNames(['Foo', 'foo', 'FOO']))
        assertEquals(['Sheet1', 'sheet11'], SpreadsheetUtil.createUniqueSheetNames(['Sheet1', 'sheet1']))
    }

    @Test
    void testCreateValidSheetNameDropsForbiddenControlChars() {
        assertEquals('xy', SpreadsheetUtil.createValidSheetName('x\u0001y'))
        // U+0000 and U+0003 are dropped like other forbidden chars, not replaced with a space
        assertEquals('ab', SpreadsheetUtil.createValidSheetName('a\u0000b'))
        assertEquals('ab', SpreadsheetUtil.createValidSheetName('a\u0003b'))
        assertEquals('empty', SpreadsheetUtil.createValidSheetName('\u0001\u0002'))
        assertEquals('empty', SpreadsheetUtil.createValidSheetName('\u0000'))
        assertEquals('empty', SpreadsheetUtil.createValidSheetName('\u0003'))
        // whitespace-only names are significant and preserved
        assertEquals(' ', SpreadsheetUtil.createValidSheetName(' '))
        assertEquals('   ', SpreadsheetUtil.createValidSheetName('   '))
        // permitted XML characters (tab, newline, carriage return) are kept
        assertEquals('a\tb\nc\rd', SpreadsheetUtil.createValidSheetName('a\tb\nc\rd'))
    }

    @Test
    void testCreateValidSheetNameCleaningBeforeTruncationAndBoundaryRepair() {
        // two forbidden controls followed by 40 a's -> 31 a's
        assertEquals('a' * 31, SpreadsheetUtil.createValidSheetName('\u0001\u0002' + 'a' * 40))
        // 30 a's, apostrophe, bbb: truncate to 31 exposes the apostrophe at the end -> space
        assertEquals(('a' * 30) + ' ', SpreadsheetUtil.createValidSheetName(('a' * 30) + '\'' + 'bbb'))
        // control followed by apostrophe: after removal the apostrophe is at both ends -> single space
        assertEquals(' ', SpreadsheetUtil.createValidSheetName('\u0001\''))
        // apostrophe exposed at the start by control removal
        assertEquals(' ab', SpreadsheetUtil.createValidSheetName('\u0001\'ab'))
        // truncation must not split a surrogate pair at the cut point
        String emoji = '😀'
        String truncated = SpreadsheetUtil.createValidSheetName('a' * 30 + emoji)
        assertEquals(30, truncated.length())
        String kept = SpreadsheetUtil.createValidSheetName('a' * 29 + emoji)
        assertEquals(31, kept.length())
        assertTrue(Character.isLowSurrogate(kept.charAt(30)))
        // a complete emoji ending exactly at the cut point must survive intact
        String emojiAtBoundary = SpreadsheetUtil.createValidSheetName('a' * 29 + emoji + 'b')
        assertEquals(31, emojiAtBoundary.length())
        assertEquals('a' * 29 + emoji, emojiAtBoundary)
        assertTrue(Character.isLowSurrogate(emojiAtBoundary.charAt(30)))
    }

    @Test
    void testCreateUniqueSheetNamesHandlesControlCleanedCollisions() {
        assertEquals(['empty', 'empty1'], SpreadsheetUtil.createUniqueSheetNames(['\u0001', 'empty']))
        // collision after truncation to reserve suffix room, surrogate-safe
        String emoji = '😀'
        String base = 'a' * 29 + emoji
        List<String> names = SpreadsheetUtil.createUniqueSheetNames([base, base])
        assertEquals(2, names.size())
        names.each { String name ->
            assertTrue(name.length() <= 31, "name exceeds 31 code units: ${name.length()}")
            assertFalse(Character.isHighSurrogate(name.charAt(name.length() - 1)),
                'name ends with an unpaired high surrogate')
        }
        assertEquals(base, names[0])
        assertTrue(names[1].endsWith('1'))
        assertNotEquals(names[0], names[1])
        // a complete emoji at the suffix cut point must not be split in half
        String emojiBase = 'a' * 28 + emoji + 'cc'
        List<String> emojiNames = SpreadsheetUtil.createUniqueSheetNames([emojiBase, emojiBase])
        emojiNames.each { String name ->
            assertTrue(name.length() <= 31, "name exceeds 31 code units: ${name.length()}")
            assertFalse(Character.isHighSurrogate(name.charAt(name.length() - 1)),
                'name ends with an unpaired high surrogate')
            assertFalse(Character.isLowSurrogate(name.charAt(name.length() - 1)),
                'name ends with an unpaired low surrogate')
        }
        assertEquals(emojiBase.substring(0, 31), emojiNames[0])
        assertTrue(emojiNames[1].endsWith('1'))
        // duplicate long names where truncation exposes an apostrophe before the suffix
        String apos = 'b' * 30 + '\''
        List<String> aposNames = SpreadsheetUtil.createUniqueSheetNames([apos, apos])
        assertEquals(('b' * 30) + ' ', aposNames[0])
        aposNames.each { String name ->
            assertFalse(name.endsWith('\''), 'name ends with an apostrophe')
            assertFalse(name.startsWith('\''), 'name starts with an apostrophe')
        }
    }

    @Test
    void testNormalizeHeaderNamesNeverRenamesRealHeaders() {
        assertEquals(['c2', 'c1'], SpreadsheetUtil.normalizeHeaderNames([null, 'c1'], 2))
        assertEquals(['x', 'x2', 'x1'], SpreadsheetUtil.normalizeHeaderNames(['x', 'x', 'x1'], 3))
        assertEquals(['c1', 'c2'], SpreadsheetUtil.normalizeHeaderNames([null, null], 2))
        assertEquals(['x', 'x1'], SpreadsheetUtil.normalizeHeaderNames(['x', 'x'], 2))
    }

    @Test
    void testDropForbiddenXmlCharsRemovesUnpairedSurrogatesOnly() {
        assertEquals('xy', SpreadsheetUtil.dropForbiddenXmlChars('x\uD800y'))
        assertEquals('xy', SpreadsheetUtil.dropForbiddenXmlChars('x\uDC00y'))
        assertEquals('xa\uD83D\uDE00b', SpreadsheetUtil.dropForbiddenXmlChars('xa\uD83D\uDE00b'))
        // a low surrogate followed by an unrelated high surrogate is two lone halves
        assertEquals('ab', SpreadsheetUtil.dropForbiddenXmlChars('a\uDC00\uD800b'))
        assertEquals('a\tb\nc\rd', SpreadsheetUtil.dropForbiddenXmlChars('a\tb\nc\rd'))
    }

    @Test
    void testToLocalDateTimeHandlesSqlDates() {
        long millis = 1_700_000_000_000L
        def expected = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime()
        assertEquals(expected, SpreadsheetUtil.toLocalDateTime(new java.sql.Date(millis)))
        assertEquals(expected, SpreadsheetUtil.toLocalDateTime(new java.sql.Timestamp(millis)))
        assertEquals(expected, SpreadsheetUtil.toLocalDateTime(new java.sql.Time(millis)))
        assertNull(SpreadsheetUtil.toLocalDateTime(null))
    }

    @Test
    void testCreateUniqueSheetNamesMaxLength() {
        // Test that numeric suffix respects 31-char limit
        String longName = 'A' * 31  // Max length name
        def names = SpreadsheetUtil.createUniqueSheetNames([longName, longName])
        assertEquals(2, names.size())
        assertTrue(names[0].length() <= 31, 'First name should be max 31 chars')
        assertTrue(names[1].length() <= 31, 'Suffixed name should be max 31 chars')
        assertNotEquals(names[0], names[1], 'Names should be unique')
    }

    @Test
    void testParseCellPosition() {
        def pos = SpreadsheetUtil.parseCellPosition('A1')
        assertEquals(1, pos.row)
        assertEquals(1, pos.column)

        pos = SpreadsheetUtil.parseCellPosition('B3')
        assertEquals(3, pos.row)
        assertEquals(2, pos.column)

        pos = SpreadsheetUtil.parseCellPosition('AA100')
        assertEquals(100, pos.row)
        assertEquals(27, pos.column)
    }

    @Test
    void testParseCellPositionInvalid() {
        assertThrows(IllegalArgumentException, () -> {
            SpreadsheetUtil.parseCellPosition(null)
        })

        assertThrows(IllegalArgumentException, () -> {
            SpreadsheetUtil.parseCellPosition('')
        })

        assertThrows(IllegalArgumentException, () -> {
            SpreadsheetUtil.parseCellPosition('1A')  // Wrong order
        })

        assertThrows(IllegalArgumentException, () -> {
            SpreadsheetUtil.parseCellPosition('ABC')  // Missing row
        })
    }

    @Test
    void testRejectLegacyXls() {
        // Should not throw for xlsx
        SpreadsheetUtil.rejectLegacyXls('test.xlsx')
        SpreadsheetUtil.rejectLegacyXls('TEST.XLSX')
        SpreadsheetUtil.rejectLegacyXls((String) null)  // null is allowed

        // Should throw for xls
        assertThrows(IllegalArgumentException, () -> {
            SpreadsheetUtil.rejectLegacyXls('test.xls')
        })

        assertThrows(IllegalArgumentException, () -> {
            SpreadsheetUtil.rejectLegacyXls('TEST.XLS')
        })
    }

}
