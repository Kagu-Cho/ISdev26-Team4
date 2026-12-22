package oit.is.team7.isdev26team4.game;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface BoardSquareMapper {

  @Select("SELECT id, x, y, name, type FROM board_square ORDER BY id")
  List<BoardSquare> findAll();
}
