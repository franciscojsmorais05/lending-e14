-- Demo data: E-14 is the last available physical item of its model.
insert into item (code, model, needs_inspection) values ('E-14', 'Laptop', false)
    on conflict (code) do nothing;
