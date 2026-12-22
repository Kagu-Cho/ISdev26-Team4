package oit.is.team7.isdev26team4.event;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.random.RandomGenerator;

import org.junit.jupiter.api.Test;

import oit.is.team7.isdev26team4.game.BoardSquare;
import oit.is.team7.isdev26team4.game.BoardSquareRepository;

/** Issue #64 ハプニングマスの配置と出来事の抽選。 */
class HappeningServiceTest {

  /** nextDouble() が常に同じ値を返す乱数。 */
  private static RandomGenerator fixed(double value) {
    return new RandomGenerator() {
      @Override
      public long nextLong() {
        return 0;
      }

      @Override
      public double nextDouble() {
        return value;
      }
    };
  }

  // AC1
  @Test
  void ハプニングマスは各10マスの5と8に置かれ進級試験と大学祭はそのまま() {
    List<Integer> happeningIds = BoardSquareRepository.createDefaultSquares().stream()
        .filter(BoardSquare::isHappening)
        .map(BoardSquare::id)
        .toList();
    assertEquals(List.of(5, 8, 15, 18, 28, 35, 38, 45, 48, 55, 58, 65, 68, 78, 85, 88, 95, 98), happeningIds);

    BoardSquareRepository repository = new BoardSquareRepository();
    assertEquals(BoardSquare.TYPE_EXAM, repository.findById(25).orElseThrow().type());
    assertEquals(BoardSquare.TYPE_EXAM, repository.findById(75).orElseThrow().type());
    assertEquals(BoardSquare.TYPE_EVENT, repository.findById(10).orElseThrow().type());
    assertEquals("ハプニング", repository.findById(5).orElseThrow().name());
  }

  @Test
  void 出来事は10種類で重みに応じて引かれる() {
    assertEquals(10, HappeningService.DECK.size());
    // 重みの合計は17.5。先頭の「急にすべてを理解した」は 0〜2 の範囲
    assertEquals("急にすべてを理解した", HappeningService.draw(fixed(0.0)).name());
    // 0.35 × 17.5 = 6.125 は4枚目「親の機嫌がいい」（5.5〜7.5）
    assertEquals("親の機嫌がいい", HappeningService.draw(fixed(0.35)).name());
    // 最後の「禁止行為で落単」は 17.0〜17.5 の範囲（まれ）
    assertEquals("禁止行為で落単", HappeningService.draw(fixed(0.99)).name());
  }
}
