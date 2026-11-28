# Decisoes do financeiro

- A stack atual (Node HTTP, JavaScript no navegador e MySQL com JSON por usuario) foi mantida nesta etapa; PostgreSQL/Prisma exigem backup e migracao separada antes de qualquer troca em producao.
- Transacoes novas guardam `amountCents` inteiro; `val` continua presente para compatibilidade com as telas e os dados antigos.
- Contas antigas recebem `initialBalanceCents` calculado a partir do saldo exibido e do historico, preservando o valor que o usuario ja ve.
- O saldo de cada conta e recalculado como saldo inicial mais entradas, menos saidas e transferencias; editar o saldo ajusta o saldo inicial sem apagar lancamentos.
- Transferencias entre contas usam `tipo: transferencia`, `val: 0`, `amountCents` e IDs das duas contas; nao entram em receitas, despesas, orcamento ou extrato mensal de resultado.
- IDs de contas usadas em transferencias sao validados dentro dos dados do usuario autenticado; transferencias entre contas iguais ou sem saldo sao recusadas.
- Contas e cartoes com movimentacoes vinculadas, saldo ou fatura em aberto nao podem ser excluidos; arquivamento com restauracao tera fluxo proprio depois.
- Gravacoes de API sao serializadas dentro de um processo Node para evitar perda de atualizacoes no JSON; multiplas instancias ainda exigem controle transacional no banco.
- Compras novas no credito recebem um mes de fatura imutavel no lancamento; o dia de fechamento (1 a 28) determina a primeira fatura e as parcelas seguintes vao para meses sucessivos. O vencimento (1 a 31) e ajustado ao ultimo dia de meses curtos.
- Cada parcela e dividida em centavos inteiros. O gasto entra uma unica vez no mes da compra; pagar a fatura reduz o saldo da conta e a divida do cartao, sem criar outra despesa. Pagamentos parciais sao aceitos ate o valor aberto.
- O campo antigo `usado` e os parcelamentos antigos continuam como saldo anterior, separados das faturas novas para evitar contagem dupla. Pagamentos desses valores legados ainda precisam de conciliacao/migracao propria; o botao antigo de apenas marcar parcela paga foi retirado porque nao descontava da conta.
- Compras de faturas ja pagas nao podem ser editadas ou apagadas antes de excluir os pagamentos. O limite disponivel considera saldo anterior, parcelamentos legados e faturas novas abertas.
- Recorrencia planejada, arquivamento/restauracao, pagamentos dos saldos legados e migracao relacional permanecem para as proximas etapas.
