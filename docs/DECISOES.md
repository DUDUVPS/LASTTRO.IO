# Decisoes do financeiro

- A stack atual (Node HTTP, JavaScript no navegador e MySQL com JSON por usuario) foi mantida nesta etapa; PostgreSQL/Prisma exigem backup e migracao separada antes de qualquer troca em producao.
- Transacoes novas guardam `amountCents` inteiro; `val` continua presente para compatibilidade com as telas e os dados antigos.
- Contas antigas recebem `initialBalanceCents` calculado a partir do saldo exibido e do historico, preservando o valor que o usuario ja ve.
- O saldo de cada conta e recalculado como saldo inicial mais entradas, menos saidas e transferencias; editar o saldo ajusta o saldo inicial sem apagar lancamentos.
- Transferencias entre contas usam `tipo: transferencia`, `val: 0`, `amountCents` e IDs das duas contas; nao entram em receitas, despesas, orcamento ou extrato mensal de resultado.
- IDs de contas usadas em transferencias sao validados dentro dos dados do usuario autenticado; transferencias entre contas iguais ou sem saldo sao recusadas.
- Contas e cartoes com movimentacoes vinculadas, saldo ou fatura em aberto nao podem ser excluidos; arquivamento com restauracao tera fluxo proprio depois.
- Gravacoes de API sao serializadas dentro de um processo Node para evitar perda de atualizacoes no JSON; multiplas instancias ainda exigem controle transacional no banco.
- Faturas por competencia, pagamento parcial, parcelamento por fatura, recorrencia planejada e migracao relacional permanecem para as proximas etapas.
