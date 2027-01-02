#!/usr/bin/env python3
"""Single-file Tic-Tac-Toe (terminal) - play vs the computer."""

import random


def print_board(board):
    rows = []
    for i in range(0, 9, 3):
        rows.append(" " + " | ".join(board[i:i + 3]) + " ")
    print("\n---+---+---\n".join(rows))


def winner(board):
    lines = [
        (0, 1, 2), (3, 4, 5), (6, 7, 8),  # rows
        (0, 3, 6), (1, 4, 7), (2, 5, 8),  # cols
        (0, 4, 8), (2, 4, 6),              # diagonals
    ]
    for a, b, c in lines:
        if board[a] == board[b] == board[c] and board[a] != " ":
            return board[a]
    if " " not in board:
        return "draw"
    return None


def available_moves(board):
    return [i for i, v in enumerate(board) if v == " "]


def minimax(board, is_maximizing):
    result = winner(board)
    if result == "O":
        return 1, None
    if result == "X":
        return -1, None
    if result == "draw":
        return 0, None

    best_move = None
    if is_maximizing:
        best_score = -2
        for move in available_moves(board):
            board[move] = "O"
            score, _ = minimax(board, False)
            board[move] = " "
            if score > best_score:
                best_score, best_move = score, move
        return best_score, best_move
    else:
        best_score = 2
        for move in available_moves(board):
            board[move] = "X"
            score, _ = minimax(board, True)
            board[move] = " "
            if score < best_score:
                best_score, best_move = score, move
        return best_score, best_move


def computer_move(board):
    # Play optimally (with a tiny bit of variety on the first move).
    if board.count(" ") == 9:
        return random.choice([0, 2, 4, 6, 8])
    _, move = minimax(board, True)
    return move


def main():
    print("=== Tic-Tac-Toe ===")
    print("You are X. Computer is O.")
    print("Enter a position 1-9 as shown below:\n")
    print_board([str(i) for i in range(1, 10)])
    print()

    board = [" "] * 9
    human_turn = True

    while True:
        print_board(board)
        result = winner(board)
        if result:
            if result == "draw":
                print("\nIt's a draw!")
            elif result == "X":
                print("\nYou win!")
            else:
                print("\nComputer wins!")
            break

        if human_turn:
            move = None
            while move is None:
                try:
                    raw = input("\nYour move (1-9), or q to quit: ").strip().lower()
                except (EOFError, KeyboardInterrupt):
                    print("\nBye!")
                    return
                if raw == "q":
                    print("Bye!")
                    return
                if not raw.isdigit() or not (1 <= int(raw) <= 9):
                    print("Please enter a number from 1 to 9.")
                    continue
                idx = int(raw) - 1
                if board[idx] != " ":
                    print("That spot is taken. Try another.")
                    continue
                move = idx
            board[move] = "X"
        else:
            move = computer_move(board)
            board[move] = "O"
            print(f"\nComputer plays {move + 1}.")

        human_turn = not human_turn


if __name__ == "__main__":
    main()
